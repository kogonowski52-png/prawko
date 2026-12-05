<?php

declare(strict_types=1);

namespace Zdajko\Promo;

use InvalidArgumentException;
use JsonException;
use Throwable;

require_once dirname(__DIR__) . '/src/bootstrap.php';

ini_set('display_errors', '0');
umask(0077);
header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');
header('X-Content-Type-Options: nosniff');

function reply(int $status, array $body): never
{
    http_response_code($status);
    echo json_encode($body, JSON_THROW_ON_ERROR);
    exit;
}

if (!httpsRequest()) reply(400, ['result' => 'HTTPS_REQUIRED']);
if (($_SERVER['REQUEST_METHOD'] ?? '') !== 'POST') {
    header('Allow: POST');
    reply(405, ['result' => 'METHOD']);
}
if (!preg_match('/\Aapplication\/json(?:\s*;|\z)/i', $_SERVER['CONTENT_TYPE'] ?? '')) {
    reply(415, ['result' => 'INVALID_REQUEST']);
}
if (!preg_match('/\ABearer ([A-Za-z0-9_-]{43})\z/', $_SERVER['HTTP_AUTHORIZATION'] ?? '', $headers)) {
    reply(401, ['result' => 'UNAUTHORIZED']);
}
$package = getenv('ZDAJKO_PROMO_PACKAGE') ?: 'pl.prawko.app';
if (!in_array($package, ['pl.prawko.app', 'pl.prawko.app.qa'], true)) reply(503, ['result' => 'UNAVAILABLE']);
try {
    $request = readRequest(file_get_contents('php://input', false, null, 0, 8193) ?: '', $package);
} catch (InvalidArgumentException|JsonException) {
    reply(400, ['result' => 'INVALID_REQUEST']);
}
try {
    // Load signing configuration before consuming any code.
    $key = checkedRsa(openssl_pkey_get_private(privateBytes('ZDAJKO_PROMO_SIGNING_KEY_FILE')));
    $play = $request['action'] === 'conversion' && getenv('ZDAJKO_PROMO_PLAY_PUBLIC_KEY_FILE')
        ? checkedRsa(openssl_pkey_get_public(privateBytes('ZDAJKO_PROMO_PLAY_PUBLIC_KEY_FILE')))
        : null;
    $service = new Promotions(promoStore(), promoHashKey());
    $result = $service->dispatch($request, $headers[1], $_SERVER['REMOTE_ADDR'] ?? '', time(), $play);
    if ($result['result'] === 'RATE_LIMITED') header('Retry-After: 900');
    $status = match ($result['result']) {
        'ACCOUNT_NOT_FOUND', 'UNAUTHORIZED' => 401,
        'RATE_LIMITED' => 429,
        default => 200,
    };
    reply($status, apiResponse($result, $request, $headers[1], time(), $key));
} catch (Throwable) {
    reply(503, ['result' => 'UNAVAILABLE']);
}
