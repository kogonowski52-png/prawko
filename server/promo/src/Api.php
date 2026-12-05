<?php

declare(strict_types=1);

namespace Zdajko\Promo;

use InvalidArgumentException;
use OpenSSLAsymmetricKey;

function readRequest(string $body, string $package): array
{
    if (strlen($body) > 8192) throw new InvalidArgumentException('Request too large.');
    $input = json_decode($body, true, 10, JSON_THROW_ON_ERROR);
    $fields = match ($input['action'] ?? '') {
        'register', 'status' => [],
        'redeem' => ['value', 'requestId'],
        'recovery' => ['key', 'requestId'],
        'restore' => ['key'],
        'conversion' => ['playProof'],
        default => throw new InvalidArgumentException('Unknown action.'),
    };
    $common = ['v', 'packageName', 'action', 'installation', 'nonce'];
    if (!is_array($input) || array_diff(array_keys($input), [...$common, ...$fields]) ||
        array_diff([...$common, ...$fields], array_keys($input)) || $input['v'] !== 1 || $input['packageName'] !== $package ||
        !secretFormat($input['installation']) || !secretFormat($input['nonce']) ||
        (in_array('requestId', $fields, true) && !secretFormat($input['requestId'] ?? null)) ||
        (in_array('key', $fields, true) && !secretFormat($input['key'] ?? null)) ||
        (in_array('value', $fields, true) && (!is_string($input['value'] ?? null) || strlen($input['value']) > 256)) ||
        (in_array('playProof', $fields, true) && !is_array($input['playProof'] ?? null))) {
        throw new InvalidArgumentException('Invalid request.');
    }
    return $input;
}

function apiResponse(array $result, array $input, string $credential, int $now, OpenSSLAsymmetricKey $key): array
{
    $status = ['result' => $result['result']];
    if (!isset($result['account'])) return $status;
    $until = $result['until'];
    $horizon = $now + OFFLINE_SECONDS;
    if ($result['access'] === 'ACTIVE' && $until !== null && $until <= $now) {
        $result['access'] = 'EXPIRED';
        $until = null;
    }
    return $status + ['proof' => signClaims([
        'v' => 1,
        'scope' => 'zdajko_promo',
        'packageName' => $input['packageName'],
        'accountId' => $result['account'],
        'credentialHash' => hash('sha256', $credential),
        'installation' => $input['installation'],
        'nonce' => $input['nonce'],
        'issuedAt' => $now,
        'expiresAt' => $until === null ? $horizon : min($horizon, $until),
        'until' => $until,
        'timedUntil' => ($result['timedUntil'] ?? 0) > $now ? $result['timedUntil'] : null,
        'lifetimeSource' => $result['lifetimeSource'] ?? null,
        'access' => $result['access'],
        'recoverySet' => $result['recoverySet'],
    ], $key)];
}
