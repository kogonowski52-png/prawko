<?php

declare(strict_types=1);

namespace Zdajko\Promo;

use InvalidArgumentException;
use OpenSSLAsymmetricKey;
use RuntimeException;

const MAX_TIMESTAMP = 253402300799;
const SECONDS_PER_DAY = 86400;
const OFFLINE_SECONDS = 72 * 3600;

function base64Url(string $bytes): string
{
    return rtrim(strtr(base64_encode($bytes), '+/', '-_'), '=');
}

function decodeBase64Url(string $value): string
{
    if (!preg_match('/\A[A-Za-z0-9_-]+\z/', $value)) {
        throw new InvalidArgumentException('Malformed base64 encoding.');
    }
    $decoded = base64_decode(strtr($value, '-_', '+/'), true);
    if ($decoded === false || base64Url($decoded) !== $value) {
        throw new InvalidArgumentException('Malformed base64 encoding.');
    }
    return $decoded;
}

function secretFormat(mixed $value): bool
{
    return is_string($value) && preg_match('/\A[A-Za-z0-9_-]{43}\z/', $value) === 1;
}

function accountFormat(mixed $value): bool
{
    return is_string($value) && preg_match('/\A[A-Za-z0-9_-]{22}\z/', $value) === 1;
}

function normalizeCode(string $code): string
{
    $code = strtoupper(trim($code));
    if (!preg_match('/\A[A-Z0-9][A-Z0-9-]{5,63}\z/', $code)) {
        throw new InvalidArgumentException('Dozwolone są litery A–Z, cyfry i łączniki. Użyj od 6 do 64 znaków.');
    }
    return $code;
}

function generateCode(): string
{
    $alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
    $code = '';
    foreach (str_split(random_bytes(16)) as $byte) {
        $code .= $alphabet[ord($byte) & 31];
    }
    return 'ZDK-' . implode('-', str_split($code, 4));
}

function hmac(string $key, string $domain, string $value): string
{
    return hash_hmac('sha256', $domain . "\0" . $value, $key);
}

function periodEnd(int $starts, int $days): int
{
    if ($days < 1 || $days > intdiv(MAX_TIMESTAMP - $starts, SECONDS_PER_DAY)) {
        throw new InvalidArgumentException('Podaj okres w dniach z datą końca przed rokiem 10000.');
    }
    return $starts + $days * SECONDS_PER_DAY;
}

function httpsRequest(): bool
{
    return in_array($_SERVER['HTTPS'] ?? '', ['on', '1'], true);
}

function privatePath(string $variable, bool $directory = false): string
{
    $configured = getenv($variable);
    $path = $configured === false ? false : realpath($configured);
    $root = realpath($_SERVER['DOCUMENT_ROOT'] ?? '');
    if ($path === false || $path === $root ||
        ($root !== false && str_starts_with($path . '/', rtrim($root, '/') . '/')) ||
        ($directory ? !is_dir($path) || !is_writable($path) : !is_file($path) || !is_readable($path))) {
        throw new RuntimeException('Required private configuration unavailable.');
    }
    return $path;
}

function privateBytes(string $variable): string
{
    $data = file_get_contents(privatePath($variable), false, null, 0, 16385);
    if ($data === false || $data === '' || strlen($data) > 16384) {
        throw new RuntimeException('Private configuration unreadable.');
    }
    return $data;
}

function promoStore(bool $initialize = false): Store
{
    return new Store(privatePath('ZDAJKO_PROMO_DIR', directory: true) . '/promo.sqlite3', $initialize);
}

function promoHashKey(): string
{
    $hex = trim(privateBytes('ZDAJKO_PROMO_HASH_KEY_FILE'));
    if (!preg_match('/\A[a-f0-9]{64}\z/i', $hex)) {
        throw new RuntimeException('A 256-bit promo hash key is required.');
    }
    return hex2bin($hex);
}

function checkedRsa(OpenSSLAsymmetricKey|false $key): OpenSSLAsymmetricKey
{
    $details = $key === false ? false : openssl_pkey_get_details($key);
    if ($details === false || $details['type'] !== OPENSSL_KEYTYPE_RSA || $details['bits'] < 2048) {
        throw new RuntimeException('A valid RSA key is required.');
    }
    return $key;
}

function signClaims(array $claims, OpenSSLAsymmetricKey $key): array
{
    $payload = json_encode($claims, JSON_THROW_ON_ERROR | JSON_UNESCAPED_SLASHES);
    if (!openssl_sign($payload, $signature, $key, OPENSSL_ALGO_SHA256)) {
        throw new RuntimeException('Signing unavailable.');
    }
    return ['payload' => base64Url($payload), 'signature' => base64Url($signature)];
}

function decodeClaims(array $envelope, OpenSSLAsymmetricKey $key): array
{
    if (count($envelope) !== 2 || !is_string($envelope['payload'] ?? null) || !is_string($envelope['signature'] ?? null)) {
        throw new InvalidArgumentException('Invalid envelope.');
    }
    $payload = decodeBase64Url($envelope['payload']);
    if (openssl_verify($payload, decodeBase64Url($envelope['signature']), $key, OPENSSL_ALGO_SHA256) !== 1) {
        throw new InvalidArgumentException('Invalid signature.');
    }
    $data = json_decode($payload, true, 10, JSON_THROW_ON_ERROR);
    if (!is_array($data)) throw new InvalidArgumentException('Invalid claims.');
    return $data;
}

function consumeBudget(Store $store, string $key, string $scope, array $limits, int $now, int $seconds): bool
{
    $store->query('DELETE FROM rate_limits WHERE expires_at <= ?', [$now]);
    $buckets = [];
    foreach ($limits as [$target, $maximum]) {
        $bucket = hmac($key, 'rate-' . $scope, $target);
        $current = $store->row('SELECT count FROM rate_limits WHERE bucket = ?', [$bucket]);
        if ($current !== null && $current['count'] >= $maximum) return false;
        $buckets[] = $bucket;
    }
    foreach ($buckets as $bucket) {
        $store->query(
            'INSERT INTO rate_limits VALUES (?, 1, ?) ON CONFLICT(bucket) DO UPDATE SET count = count + 1',
            [$bucket, $now + $seconds],
        );
    }
    return true;
}
