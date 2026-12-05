<?php

declare(strict_types=1);

const APP_PACKAGE = 'pl.prawko.app';
const PRODUCT = 'zdajko_premium_lifetime';
const PREPAID_PRODUCT = 'zdajko_premium';
const PREPAID_PLANS = ['week' => 'P1W', 'month' => 'P1M', 'quarter' => 'P3M'];
const PURCHASE_OPTION = 'lifetime';
const OAUTH_URL = 'https://oauth2.googleapis.com/token';
const PUBLISHER = 'https://androidpublisher.googleapis.com/androidpublisher/v3/applications/' . APP_PACKAGE;
const MAX_REQUEST_LENGTH = 4096;
const ENTITLEMENT_SECONDS = 7 * 24 * 60 * 60;
const PREPAID_PROOF_SECONDS = 24 * 60 * 60;

function base64Url(string $bytes): string
{
    return rtrim(strtr(base64_encode($bytes), '+/', '-_'), '=');
}

function json(array $data): string
{
    return json_encode($data, JSON_THROW_ON_ERROR | JSON_UNESCAPED_SLASHES);
}

function signBytes(string $payload, OpenSSLAsymmetricKey $key): string
{
    if (!openssl_sign($payload, $signature, $key, OPENSSL_ALGO_SHA256)) {
        throw new RuntimeException('signing unavailable');
    }
    return base64Url($signature);
}

function privateFile(string $variable): string
{
    $configured = getenv($variable);
    $filename = $configured === false ? false : realpath($configured);
    $root = realpath($_SERVER['DOCUMENT_ROOT'] ?? '');
    if ($filename === false || $root === false || $root === '/' || !is_file($filename) ||
        str_starts_with($filename, rtrim($root, '/') . '/') || !is_readable($filename)) {
        throw new RuntimeException('private configuration unavailable');
    }
    $value = @file_get_contents($filename, false, null, 0, 16385);
    if ($value === false || $value === '' || strlen($value) > 16384) {
        throw new RuntimeException('private configuration unreadable');
    }
    return $value;
}

function rsaKey(string $pem): OpenSSLAsymmetricKey
{
    $key = openssl_pkey_get_private($pem);
    $details = $key === false ? false : openssl_pkey_get_details($key);
    if ($details === false || $details['type'] !== OPENSSL_KEYTYPE_RSA || $details['bits'] < 2048) {
        throw new RuntimeException('RSA key unavailable');
    }
    return $key;
}

function requestData(string $body): array
{
    if (strlen($body) > MAX_REQUEST_LENGTH) {
        throw new InvalidArgumentException('request too large');
    }
    $data = json_decode($body, true, 8, JSON_THROW_ON_ERROR);
    if (!is_array($data)) {
        throw new InvalidArgumentException('invalid request');
    }
    $version = $data['v'] ?? 1;
    $product = $data['productId'] ?? PRODUCT;
    if (!in_array($version, [1, 2], true) || !in_array($product, [PRODUCT, PREPAID_PRODUCT], true) ||
        ($version === 1 && $product !== PRODUCT) ||
        array_diff(array_keys($data), ['v', 'productId', 'installation', 'nonce', 'purchaseToken'])) {
        throw new InvalidArgumentException('unsupported verification request');
    }
    foreach (['installation', 'nonce'] as $name) {
        if (!is_string($data[$name] ?? null) || !preg_match('/\A[A-Za-z0-9_-]{43}\z/', $data[$name])) {
            throw new InvalidArgumentException('invalid proof request');
        }
    }
    if (array_key_exists('purchaseToken', $data) &&
        (!is_string($data['purchaseToken']) || !preg_match('/\A[\x21-\x7e]{16,2048}\z/', $data['purchaseToken']))) {
        throw new InvalidArgumentException('invalid purchase token');
    }
    return $data + ['v' => $version, 'productId' => $product];
}

function responseProof(array $request, string $state, OpenSSLAsymmetricKey $key, int $now, array $term = []): array
{
    $version = $request['v'] ?? 1;
    $product = $request['productId'] ?? PRODUCT;
    $expires = $now + ($state !== 'ENTITLED' ? 120 : ($version === 2 ? PREPAID_PROOF_SECONDS : ENTITLEMENT_SECONDS));
    if ($state === 'ENTITLED' && $product === PREPAID_PRODUCT) {
        $expires = min($expires, $term['paidUntil']);
        if ($expires <= $now) {
            $state = 'EXPIRED';
            $expires = $now + 120;
            $term = [];
        }
    }
    $payload = json([
        'v' => $version,
        'packageName' => APP_PACKAGE,
        'productId' => $product,
        'installation' => $request['installation'],
        'nonce' => $request['nonce'],
        'tokenHash' => array_key_exists('purchaseToken', $request) ? hash('sha256', $request['purchaseToken']) : '',
        'status' => $state,
        'issuedAt' => $now,
        'expiresAt' => $expires,
    ] + $term);
    return ['payload' => base64Url($payload), 'signature' => signBytes($payload, $key)];
}

function googleRequest(string $url, array $headers, ?string $body = null): array
{
    $handle = curl_init($url);
    if ($handle === false) {
        throw new RuntimeException('HTTP unavailable');
    }
    $reply = '';
    curl_setopt_array($handle, [
        CURLOPT_PROTOCOLS => CURLPROTO_HTTPS,
        CURLOPT_FOLLOWLOCATION => false,
        CURLOPT_CONNECTTIMEOUT => 3,
        CURLOPT_TIMEOUT => 5,
        CURLOPT_HTTPHEADER => $headers,
        CURLOPT_WRITEFUNCTION => static function ($handle, string $chunk) use (&$reply): int {
            if (strlen($reply) + strlen($chunk) > 65536) {
                return 0;
            }
            $reply .= $chunk;
            return strlen($chunk);
        },
    ]);
    if ($body !== null) {
        curl_setopt($handle, CURLOPT_POST, true);
        curl_setopt($handle, CURLOPT_POSTFIELDS, $body);
    }
    try {
        if (curl_exec($handle) !== true) {
            throw new RuntimeException('Google connection unavailable');
        }
        $status = curl_getinfo($handle, CURLINFO_RESPONSE_CODE);
        $data = $reply === '' ? [] : json_decode($reply, true, 24, JSON_THROW_ON_ERROR);
        if (!is_array($data)) {
            throw new RuntimeException('invalid Google response');
        }
        return [$status, $data];
    } finally {
        curl_close($handle);
    }
}

function googleAccessToken(string $email, OpenSSLAsymmetricKey $serviceKey): string
{
    $now = time();
    $header = base64Url(json(['alg' => 'RS256', 'typ' => 'JWT']));
    $claims = base64Url(json([
        'iss' => $email, 'scope' => 'https://www.googleapis.com/auth/androidpublisher',
        'aud' => OAUTH_URL, 'iat' => $now, 'exp' => $now + 300,
    ]));
    $unsigned = $header . '.' . $claims;
    [$status, $data] = googleRequest(OAUTH_URL, ['Content-Type: application/x-www-form-urlencoded'], http_build_query([
        'grant_type' => 'urn:ietf:params:oauth:grant-type:jwt-bearer',
        'assertion' => $unsigned . '.' . signBytes($unsigned, $serviceKey),
    ]));
    $access = $data['access_token'] ?? null;
    if ($status !== 200 || !is_string($access) || !preg_match('/\A[\x21-\x7e]{16,4096}\z/', $access)) {
        throw new RuntimeException('Google credentials could not be used');
    }
    return $access;
}

function verifyActiveProduct(callable $publisher): void
{
    [$status, $product] = $publisher(PUBLISHER . '/oneTimeProducts/' . PRODUCT);
    if ($status === 200 && ($product['packageName'] ?? '') === APP_PACKAGE && ($product['productId'] ?? '') === PRODUCT) {
        foreach ($product['purchaseOptions'] ?? [] as $option) {
            if (($option['purchaseOptionId'] ?? '') === PURCHASE_OPTION && ($option['state'] ?? '') === 'ACTIVE' &&
                isset($option['buyOption']) && ($option['buyOption']['multiQuantityEnabled'] ?? false) === false) {
                return;
            }
        }
    }
    throw new RuntimeException('the one-time product is not ready');
}

/** Returns the verdict and whether Google still requires acknowledgement. */
function classifyPurchase(int $httpStatus, array $data): array
{
    if ($httpStatus === 410 && isset($data['error'])) {
        return ['REVOKED', false];
    }
    if ($httpStatus !== 200) {
        throw new RuntimeException('purchase lookup failed');
    }
    $state = $data['purchaseStateContext']['purchaseState'] ?? '';
    if ($state === 'CANCELLED') {
        return ['REVOKED', false];
    }
    $items = $data['productLineItem'] ?? [];
    $item = $items[0] ?? [];
    if (!is_array($items) || count($items) !== 1 || ($item['productId'] ?? null) !== PRODUCT) {
        return ['REVOKED', false];
    }
    if ($state === 'PENDING') {
        return ['PENDING', false];
    }
    if ($state !== 'PURCHASED') {
        throw new RuntimeException('Google returned unknown purchase status');
    }
    $offer = $item['productOfferDetails'] ?? [];
    if (isset($offer['rentOfferDetails']) || isset($offer['preorderOfferDetails']) ||
        ($offer['purchaseOptionId'] ?? '') !== PURCHASE_OPTION ||
        (int)($offer['quantity'] ?? 1) !== 1 ||
        (isset($offer['refundableQuantity']) && (int)$offer['refundableQuantity'] === 0) ||
        ($offer['consumptionState'] ?? '') === 'CONSUMPTION_STATE_CONSUMED') {
        return ['REVOKED', false];
    }
    $acknowledgement = $data['acknowledgementState'] ?? '';
    return match ($acknowledgement) {
        'ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED' => ['ENTITLED', false],
        'ACKNOWLEDGEMENT_STATE_PENDING' => ['ENTITLED', true],
        default => throw new RuntimeException('Google returned unknown acknowledgement state'),
    };
}

function checkPurchase(string $token, callable $publisher): string
{
    $encoded = rawurlencode($token);
    $lookup = PUBLISHER . '/purchases/productsv2/tokens/' . $encoded;
    [$state, $needsAcknowledgement] = classifyPurchase(...$publisher($lookup));
    if (!$needsAcknowledgement) {
        return $state;
    }
    $acknowledge = PUBLISHER . '/purchases/products/' . PRODUCT . '/tokens/' . $encoded . ':acknowledge';
    [$status] = $publisher($acknowledge, '{}');
    if ($status === 200 || $status === 204) {
        return 'ENTITLED';
    }
    // A concurrent request can already have acknowledged the same purchase.
    [$state, $stillPending] = classifyPurchase(...$publisher($lookup));
    if ($stillPending) {
        throw new RuntimeException('purchase acknowledgement failed');
    }
    return $state;
}

function verifyPrepaidProduct(callable $publisher): void
{
    [$status, $product] = $publisher(PUBLISHER . '/subscriptions/' . PREPAID_PRODUCT);
    if ($status === 200 && ($product['packageName'] ?? '') === APP_PACKAGE && ($product['productId'] ?? '') === PREPAID_PRODUCT) {
        foreach ($product['basePlans'] ?? [] as $plan) {
            $duration = PREPAID_PLANS[$plan['basePlanId'] ?? ''] ?? null;
            if ($duration !== null && ($plan['state'] ?? '') === 'ACTIVE' &&
                ($plan['prepaidBasePlanType']['billingPeriodDuration'] ?? null) === $duration) {
                return;
            }
        }
    }
    throw new RuntimeException('the prepaid product is not ready');
}

function googleTime(mixed $value): int
{
    if (!is_string($value) || !preg_match('/\A(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})(?:\.\d{1,9})?Z\z/', $value, $match)) {
        throw new RuntimeException('invalid Google timestamp');
    }
    $date = new DateTimeImmutable($match[1] . 'Z');
    if ($date->format('Y-m-d\TH:i:s') !== $match[1]) {
        throw new RuntimeException('invalid Google calendar date');
    }
    return $date->getTimestamp();
}

/** Use the verified end time of an allowlisted prepaid line item. No duration is calculated from the purchase date. */
function classifyPrepaid(int $status, array $data, string $token, int $now): array
{
    if (in_array($status, [404, 410], true) && isset($data['error'])) {
        return ['REVOKED', false, []];
    }
    if ($status !== 200) {
        throw new RuntimeException('subscription lookup failed');
    }
    // The v2 lookup nests the token under the fixed application package. Reject a conflicting package if returned.
    if (($data['packageName'] ?? APP_PACKAGE) !== APP_PACKAGE || isset($data['canceledStateContext']['replacementCancellation'])) {
        return ['REVOKED', false, []];
    }
    $linked = $data['linkedPurchaseToken'] ?? null;
    if ($linked !== null && (!is_string($linked) || !preg_match('/\A[\x21-\x7e]{16,2048}\z/', $linked) || $linked === $token)) {
        throw new RuntimeException('invalid linked purchase');
    }
    $items = $data['lineItems'] ?? [];
    if (!is_array($items) || !array_is_list($items)) throw new RuntimeException('invalid prepaid line items');
    $term = [];
    $matches = false;
    foreach ($items as $item) {
        if (!is_array($item)) throw new RuntimeException('invalid prepaid line item');
        $base = $item['offerDetails']['basePlanId'] ?? '';
        if (($item['productId'] ?? '') !== PREPAID_PRODUCT || !is_string($base) || !isset(PREPAID_PLANS[$base]) ||
            !is_array($item['prepaidPlan'] ?? null) || isset($item['autoRenewingPlan'])) {
            continue;
        }
        $matches = true;
        if (!isset($item['expiryTime'])) continue;
        $until = googleTime($item['expiryTime']);
        if ($until <= ($term['paidUntil'] ?? 0)) continue;
        $term = ['basePlanId' => $base, 'paidUntil' => $until];
        if (isset($item['prepaidPlan']['allowExtendAfterTime'])) {
            $term['extendAfter'] = googleTime($item['prepaidPlan']['allowExtendAfterTime']);
        }
    }
    if (!$matches) return ['REVOKED', false, []];
    $state = $data['subscriptionState'] ?? '';
    if ($state === 'SUBSCRIPTION_STATE_PENDING') return ['PENDING', false, []];
    if (!in_array($state, ['SUBSCRIPTION_STATE_ACTIVE', 'SUBSCRIPTION_STATE_CANCELED'], true) || !$term) {
        if ($state === 'SUBSCRIPTION_STATE_EXPIRED' && $term && $term['paidUntil'] <= $now) return ['EXPIRED', false, []];
        return ['REVOKED', false, []];
    }
    if ($term['paidUntil'] <= $now) return ['EXPIRED', false, []];
    // Optional attribution metadata for the promo service. Google supplies this time,
    // and top-ups and license-test purchases do not count as a new paid conversion.
    if ($linked === null && !array_key_exists('testPurchase', $data) && isset($data['startTime'])) {
        try {
            $started = googleTime($data['startTime']);
            if ($started > 0 && $started <= $now) $term['purchaseStartedAt'] = $started;
        } catch (RuntimeException) {
            // Malformed optional analytics metadata never delays a purchase acknowledgement.
        }
    }
    $ack = $data['acknowledgementState'] ?? '';
    return match ($ack) {
        'ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED' => ['ENTITLED', false, $term],
        'ACKNOWLEDGEMENT_STATE_PENDING' => ['ENTITLED', true, $term],
        default => throw new RuntimeException('Google returned unknown acknowledgement state'),
    };
}

function checkPrepaid(string $token, callable $publisher, int $now): array
{
    $lookup = PUBLISHER . '/purchases/subscriptionsv2/tokens/' . rawurlencode($token);
    [$status, $data] = $publisher($lookup);
    [$state, $needsAck, $term] = classifyPrepaid($status, $data, $token, $now);
    if (!$needsAck) return [$state, $term];
    $ack = PUBLISHER . '/purchases/subscriptions/' . PREPAID_PRODUCT . '/tokens/' . rawurlencode($token) . ':acknowledge';
    [$status] = $publisher($ack, '{}');
    if (in_array($status, [200, 204], true)) return [$state, $term];
    [$status, $data] = $publisher($lookup);
    [$state, $needsAck, $term] = classifyPrepaid($status, $data, $token, $now);
    if ($needsAck) throw new RuntimeException('subscription acknowledgement failed');
    return [$state, $term];
}

final class VerificationLimit extends RuntimeException {}

function checkRequestBudget(SQLite3 $db, array $request, string $peer, int $now): void
{
    $db->enableExceptions(true);
    $db->busyTimeout(1500);
    $db->exec('CREATE TABLE IF NOT EXISTS request_budget (bucket TEXT, window INTEGER, total INTEGER, PRIMARY KEY(bucket, window))');
    $db->exec('CREATE TABLE IF NOT EXISTS request_nonce (id TEXT PRIMARY KEY, expires INTEGER NOT NULL)');
    $db->exec('BEGIN IMMEDIATE');
    try {
        $window = intdiv($now, 60);
        $db->exec('DELETE FROM request_budget WHERE window < ' . ($window - 1));
        $db->exec('DELETE FROM request_nonce WHERE expires < ' . $now);
        $nonce = $db->prepare('INSERT OR IGNORE INTO request_nonce VALUES (:id, :expires)');
        $nonce->bindValue(':id', hash('sha256', $request['installation'] . ':' . $request['nonce']), SQLITE3_TEXT);
        $nonce->bindValue(':expires', $now + 600, SQLITE3_INTEGER);
        $nonce->execute()->finalize();
        if ($db->changes() !== 1) throw new VerificationLimit('repeated nonce', 409);
        $keys = ['all' => 600, 'ip:' . hash('sha256', $peer) => 80, 'device:' . hash('sha256', $request['installation']) => 20];
        if (isset($request['purchaseToken'])) $keys['purchase:' . hash('sha256', $request['purchaseToken'])] = 12;
        $write = $db->prepare('INSERT INTO request_budget VALUES (:key, :window, 1) ON CONFLICT(bucket, window) DO UPDATE SET total=total+1');
        $read = $db->prepare('SELECT total FROM request_budget WHERE bucket=:key AND window=:window');
        foreach ($keys as $bucket => $limit) {
            $write->bindValue(':key', $bucket, SQLITE3_TEXT);
            $write->bindValue(':window', $window, SQLITE3_INTEGER);
            $write->execute()->finalize();
            $read->bindValue(':key', $bucket, SQLITE3_TEXT);
            $read->bindValue(':window', $window, SQLITE3_INTEGER);
            $result = $read->execute();
            $count = $result->fetchArray(SQLITE3_NUM)[0];
            $result->finalize();
            if ($count > $limit) throw new VerificationLimit('request budget exhausted', 429);
            $write->reset();
            $read->reset();
        }
        $db->exec('COMMIT');
    } catch (Throwable $error) {
        $db->exec('ROLLBACK');
        throw $error;
    }
}

function limitRequest(array $request, int $now): void
{
    $path = realpath(getenv('ZDAJKO_RATE_LIMIT_DIR') ?: '');
    $root = realpath($_SERVER['DOCUMENT_ROOT'] ?? '');
    if (!$path || !$root || $path === $root || str_starts_with($path . '/', rtrim($root, '/') . '/') || !is_dir($path) || !is_writable($path)) {
        throw new RuntimeException('private verification directory unavailable');
    }
    $previous = umask(0077);
    try {
        $db = new SQLite3($path . '/verification.sqlite3');
        checkRequestBudget($db, $request, $_SERVER['REMOTE_ADDR'] ?? '', $now);
        $db->close();
    } finally {
        umask($previous);
    }
}

function serveVerification(): void
{
    header('Content-Type: application/json; charset=utf-8');
    header('Cache-Control: no-store');
    header('X-Content-Type-Options: nosniff');
    if (($_SERVER['HTTPS'] ?? '') !== 'on' && ($_SERVER['HTTPS'] ?? '') !== '1') {
        http_response_code(400);
        echo '{"error":"require_https"}';
        return;
    }
    if (($_SERVER['REQUEST_METHOD'] ?? '') !== 'POST') {
        header('Allow: POST');
        http_response_code(405);
        echo '{"error":"method"}';
        return;
    }
    try {
        $raw = file_get_contents('php://input', false, null, 0, MAX_REQUEST_LENGTH + 1);
        $request = requestData($raw === false ? '' : $raw);
    } catch (JsonException | InvalidArgumentException $error) {
        http_response_code(400);
        echo '{"error":"invalid_request"}';
        return;
    }

    try {
        if (getenv('ZDAJKO_BILLING_ENABLED') !== '1' || !extension_loaded('curl') || !extension_loaded('sqlite3')) {
            throw new RuntimeException('verification disabled');
        }
        $checkedAt = time();
        limitRequest($request, $checkedAt);
        $signingKey = rsaKey(privateFile('ZDAJKO_ENTITLEMENT_KEY_FILE'));
        $account = json_decode(privateFile('ZDAJKO_GOOGLE_ACCOUNT_FILE'), true, 16, JSON_THROW_ON_ERROR);
        $email = $account['client_email'] ?? '';
        if (($account['type'] ?? '') !== 'service_account' || !is_string($email) || !filter_var($email, FILTER_VALIDATE_EMAIL)) {
            throw new RuntimeException('service account unavailable');
        }
        $serviceKey = rsaKey($account['private_key'] ?? '');
        $access = googleAccessToken($email, $serviceKey);
        $publisher = static function (string $url, ?string $body = null) use ($access) {
            return googleRequest($url, ['Authorization: Bearer ' . $access, 'Content-Type: application/json'], $body);
        };
        $prepaid = $request['productId'] === PREPAID_PRODUCT;
        $term = [];
        if (isset($request['purchaseToken'])) {
            if ($prepaid) [$state, $term] = checkPrepaid($request['purchaseToken'], $publisher, $checkedAt);
            else $state = checkPurchase($request['purchaseToken'], $publisher);
        } else {
            if ($prepaid) verifyPrepaidProduct($publisher);
            else verifyActiveProduct($publisher);
            $state = 'READY';
        }
        echo json(responseProof($request, $state, $signingKey, time(), $term));
    } catch (VerificationLimit $error) {
        $status = $error->getCode();
        if ($status === 429) header('Retry-After: 60');
        http_response_code($status);
        echo '{"error":"verification_limited"}';
    } catch (Throwable $error) {
        // The raw token, account, receipt and Google response must stay out of logs.
        http_response_code(503);
        echo '{"error":"verification_unavailable"}';
    }
}

if (PHP_SAPI !== 'cli') {
    ini_set('display_errors', '0');
    serveVerification();
}
