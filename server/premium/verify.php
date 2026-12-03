<?php

declare(strict_types=1);

const APP_PACKAGE = 'pl.prawko.app';
const PRODUCT = 'zdajko_premium_lifetime';
const PURCHASE_OPTION = 'lifetime';
const OAUTH_URL = 'https://oauth2.googleapis.com/token';
const PUBLISHER = 'https://androidpublisher.googleapis.com/androidpublisher/v3/applications/' . APP_PACKAGE;
const MAX_REQUEST_LENGTH = 4096;
const ENTITLEMENT_SECONDS = 7 * 24 * 60 * 60;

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
    foreach (['installation', 'nonce'] as $name) {
        if (!is_string($data[$name] ?? null) || !preg_match('/\A[A-Za-z0-9_-]{43}\z/', $data[$name])) {
            throw new InvalidArgumentException('invalid proof request');
        }
    }
    if (array_key_exists('purchaseToken', $data) &&
        (!is_string($data['purchaseToken']) || !preg_match('/\A[\x21-\x7e]{16,2048}\z/', $data['purchaseToken']))) {
        throw new InvalidArgumentException('invalid purchase token');
    }
    return $data;
}

function responseProof(array $request, string $state, OpenSSLAsymmetricKey $key, int $now): array
{
    $payload = json([
        'v' => 1,
        'packageName' => APP_PACKAGE,
        'productId' => PRODUCT,
        'installation' => $request['installation'],
        'nonce' => $request['nonce'],
        'tokenHash' => array_key_exists('purchaseToken', $request) ? hash('sha256', $request['purchaseToken']) : '',
        'status' => $state,
        'issuedAt' => $now,
        'expiresAt' => $now + ($state === 'ENTITLED' ? ENTITLEMENT_SECONDS : 120),
    ]);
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
        if (getenv('ZDAJKO_BILLING_ENABLED') !== '1' || !extension_loaded('curl')) {
            throw new RuntimeException('verification disabled');
        }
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
        if (isset($request['purchaseToken'])) {
            $state = checkPurchase($request['purchaseToken'], $publisher);
        } else {
            verifyActiveProduct($publisher);
            $state = 'READY';
        }
        echo json(responseProof($request, $state, $signingKey, time()));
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
