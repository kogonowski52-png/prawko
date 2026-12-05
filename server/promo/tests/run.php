<?php

declare(strict_types=1);

namespace Zdajko\Promo;

use InvalidArgumentException;
use RuntimeException;
use Throwable;

if (PHP_SAPI !== 'cli') {
    http_response_code(404);
    exit;
}
require_once dirname(__DIR__) . '/src/bootstrap.php';
require_once dirname(__DIR__) . '/src/Admin.php';

const NOW = 1796428800;
const HASH_KEY = 'test-fixture-secret-only-do-not-use';

function equal(mixed $actual, mixed $expected): void
{
    if ($actual !== $expected) {
        throw new RuntimeException('Unexpected result: ' . json_encode($actual) . ' instead of ' . json_encode($expected));
    }
}

function denied(callable $action): void
{
    try {
        $action();
    } catch (InvalidArgumentException) {
        return;
    }
    throw new RuntimeException('Expected validation to fail.');
}

function token(): string
{
    return base64Url(random_bytes(32));
}

function device(): array
{
    return [token(), token()];
}

function command(Promotions $service, array $device, string $action, array $values = [], int $time = NOW, ?\OpenSSLAsymmetricKey $key = null): array
{
    $request = ['v' => 1, 'packageName' => 'pl.prawko.app', 'nonce' => token(), 'installation' => $device[0], 'action' => $action] + $values;
    $normalized = readRequest(json_encode($request, JSON_THROW_ON_ERROR), 'pl.prawko.app');
    return $service->dispatch($normalized, $device[1], '192.0.2.1', $time, $key);
}

function fixture(callable $test): void
{
    $dir = sys_get_temp_dir() . '/zdajko-test-' . bin2hex(random_bytes(8));
    mkdir($dir, 0700);
    $filename = $dir . '/promo.sqlite3';
    $store = new Store($filename, true);
    $store->query('INSERT INTO admins (username,password_hash) VALUES (?,?)', ['operator', password_hash('fixture-password-not-for-use', PASSWORD_ARGON2ID)]);
    $admin = new Admin($store, HASH_KEY);
    $admin->mutate(1, 'campaign', ['campaign' => 'TEST'], NOW);
    try {
        $test($store, $admin, new Promotions($store, HASH_KEY), $filename, $dir);
    } finally {
        unset($store, $admin);
        foreach (glob($dir . '/*') as $file) unlink($file);
        rmdir($dir);
    }
}

function code(Admin $admin, string $value, array $extra = []): array
{
    $result = $admin->mutate(1, 'generate', $extra + [
        'campaignId' => '1', 'quantity' => '1', 'duration' => 'days', 'days' => '7',
        'activationLimit' => '1', 'code' => $value,
    ], NOW);
    equal($result['codes'], [$value]);
    return ['value' => $value, 'requestId' => token()];
}

$tests = [
    'code HMAC, start time, idempotency and the two used-code messages' => static function (): void {
        fixture(static function (Store $db, Admin $admin, Promotions $service): void {
            $input = code($admin, 'TESTZDAJKO');
            $first = device();
            equal(command($service, $first, 'redeem', ['value' => 'TESTOTHER', 'requestId' => token()])['result'], 'INVALID_CODE');
            $activated = command($service, $first, 'redeem', $input, NOW + 100);
            equal($activated['result'], 'ACTIVATED');
            equal($activated['until'], NOW + 100 + 7 * SECONDS_PER_DAY);
            equal(command($service, $first, 'redeem', $input, NOW + 100), $activated);
            equal(command($service, $first, 'redeem', ['value' => 'TESTOTHER', 'requestId' => $input['requestId']], NOW + 100)['result'], 'REQUEST_CONFLICT');
            equal(command($service, $first, 'redeem', ['requestId' => token()] + $input, NOW + 100)['result'], 'ALREADY_ACTIVATED');
            equal(command($service, device(), 'redeem', $input, NOW + 101)['result'], 'ALREADY_USED');
            equal($db->value('SELECT COUNT(*) FROM redemptions'), 1);
            equal($db->value('SELECT digest FROM codes'), hmac(HASH_KEY, 'code', 'TESTZDAJKO'));
            equal($db->value('SELECT masked FROM codes'), '••••-KO');
        });
    },
    'limit, disable, enabling and scheduled promotions are enforced' => static function (): void {
        fixture(static function (Store $db, Admin $admin, Promotions $service): void {
            $input = code($admin, 'TESTLIMIT', ['activationLimit' => '2']);
            $id = $db->value('SELECT id FROM codes');
            $admin->mutate(1, 'toggle', ['id' => $id, 'active' => '0'], NOW);
            equal(command($service, device(), 'redeem', $input)['result'], 'DISABLED_CODE');
            $admin->mutate(1, 'toggle', ['id' => $id, 'active' => '1'], NOW);
            equal(command($service, device(), 'redeem', $input)['result'], 'ACTIVATED');
            equal(command($service, device(), 'redeem', $input)['result'], 'ACTIVATED');
            equal(command($service, device(), 'redeem', $input)['result'], 'LIMIT_REACHED');
            $admin->mutate(1, 'limit', ['id' => $id, 'activationLimit' => ''], NOW);
            equal(command($service, device(), 'redeem', $input)['result'], 'ACTIVATED');
            $start = (new \DateTimeImmutable('@' . (NOW + 3600)))->setTimezone(new \DateTimeZone(ADMIN_ZONE));
            $end = $start->modify('+1 hour');
            $scheduled = code($admin, 'TESTWINDOW', ['startsAt' => $start->format('Y-m-d\TH:i'), 'endsAt' => $end->format('Y-m-d\TH:i')]);
            equal(command($service, device(), 'redeem', $scheduled)['result'], 'NOT_STARTED');
            equal(command($service, device(), 'redeem', $scheduled, $end->getTimestamp())['result'], 'EXPIRED_CODE');
        });
    },
    'stacked access, explicit revocation, expired status and lifetime' => static function (): void {
        fixture(static function (Store $db, Admin $admin, Promotions $service): void {
            $user = device();
            $first = command($service, $user, 'redeem', code($admin, 'TESTFIRST', ['days' => '3']));
            $account = $first['account'];
            $second = command($service, $user, 'redeem', code($admin, 'TESTSECOND', ['days' => '14']), NOW + 10);
            equal($second['until'], NOW + 17 * SECONDS_PER_DAY);
            $primaryGrant = $db->value('SELECT id FROM grants WHERE activated_at = ?', [NOW]);
            denied(fn () => $admin->mutate(1, 'revoke', ['id' => $primaryGrant, 'reason' => 'Test'], NOW + 100));
            $admin->mutate(1, 'revoke', ['id' => $primaryGrant, 'reason' => 'Test', 'confirmed' => '1'], NOW + 100);
            equal(command($service, $user, 'status', time: NOW + 100)['until'], NOW + 100 + 14 * SECONDS_PER_DAY);
            equal(command($service, $user, 'status', time: NOW + 101 + 14 * SECONDS_PER_DAY)['access'], 'EXPIRED');
            $lifetime = command($service, $user, 'redeem', code($admin, 'TESTLIFETIME', ['duration' => 'lifetime']), NOW + 102 + 14 * SECONDS_PER_DAY);
            equal($lifetime['access'], 'ACTIVE');
            equal($lifetime['until'], null);
            $admin->mutate(1, 'archive', ['campaignId' => '1'], NOW + 103 + 14 * SECONDS_PER_DAY);
            equal(command($service, $user, 'status', time: NOW + 400 * SECONDS_PER_DAY)['access'], 'ACTIVE');
            equal($db->value('SELECT COUNT(*) FROM grants WHERE account_id = ?', [$account]), 3);
        });
    },
    'manual grant, reinstall recovery and rotation bind a durable account' => static function (): void {
        fixture(static function (Store $db, Admin $admin, Promotions $service): void {
            $old = device();
            $initial = command($service, $old, 'register');
            $account = $initial['account'];
            $admin->mutate(1, 'grant', ['account' => $account, 'duration' => 'lifetime', 'note' => 'Uprawnienie testowe'], NOW);
            $key = token();
            $input = ['key' => $key, 'requestId' => token()];
            equal(command($service, $old, 'recovery', $input)['result'], 'RECOVERY_SET');
            equal(command($service, $old, 'recovery', $input)['result'], 'RECOVERY_SET');
            $new = device();
            $restored = command($service, $new, 'restore', ['key' => $key]);
            equal($restored['account'], $account);
            equal($restored['access'], 'ACTIVE');
            equal(command($service, [token(), $new[1]], 'status')['result'], 'UNAUTHORIZED');
            $newerKey = token();
            equal(command($service, $new, 'recovery', ['key' => $newerKey, 'requestId' => token()])['result'], 'RECOVERY_SET');
            equal(command($service, $old, 'recovery', $input)['result'], 'REQUEST_CONFLICT');
            equal(command($service, device(), 'restore', ['key' => $key])['result'], 'RECOVERY_INVALID');
            equal(command($service, device(), 'restore', ['key' => $newerKey])['account'], $account);
            equal($db->value('SELECT recovery_hash FROM accounts WHERE id = ?', [$account]), hmac(HASH_KEY, 'recovery', $newerKey));
        });
    },
    'brute force is temporarily blocked and unauthorized admin operations fail' => static function (): void {
        fixture(static function (Store $db, Admin $admin, Promotions $service): void {
            $user = device();
            for ($i = 0; $i < 6; $i++) {
                equal(command($service, $user, 'redeem', ['value' => 'TESTWRONG', 'requestId' => token()])['result'], 'INVALID_CODE');
            }
            $input = code($admin, 'TESTGOODCODE');
            equal(command($service, $user, 'redeem', $input)['result'], 'RATE_LIMITED');
            equal(command($service, $user, 'redeem', $input, NOW + 901)['result'], 'ACTIVATED');
            denied(fn () => $admin->mutate(42, 'toggle', ['id' => $db->value('SELECT id FROM codes'), 'active' => '0'], NOW));
            denied(fn () => readRequest('{"v":1,"action":"grant"}', 'pl.prawko.app'));
            equal($admin->login('ordinary-user', 'invalid', '192.0.2.1', NOW), null);
            equal($admin->login('operator', 'fixture-password-not-for-use', '192.0.2.1', NOW), 1);
            $db->query('UPDATE admins SET active = 0');
            equal($admin->operator(1), null);
            denied(fn () => $admin->mutate(1, 'campaign', ['campaign' => 'No access'], NOW));
        });
    },
    'signed promo responses bind account, device, nonce and 72-hour lease' => static function (): void {
        $rsa = openssl_pkey_new(['private_key_type' => OPENSSL_KEYTYPE_RSA, 'private_key_bits' => 2048]);
        $public = openssl_pkey_get_public(openssl_pkey_get_details($rsa)['key']);
        $installation = token();
        $credential = token();
        $request = ['packageName' => 'pl.prawko.app', 'nonce' => token(), 'installation' => $installation];
        foreach ([NOW + 60, NOW + 120 * 3600, null] as $until) {
            $result = ['result' => 'ACTIVATED', 'account' => base64Url(random_bytes(16)), 'until' => $until, 'access' => 'ACTIVE', 'recoverySet' => false];
            $proof = apiResponse($result, $request, $credential, NOW, $rsa)['proof'];
            $claims = decodeClaims($proof, $public);
            equal($claims['installation'], $installation);
            equal($claims['credentialHash'], hash('sha256', $credential));
            equal($claims['nonce'], $request['nonce']);
            equal($claims['expiresAt'], min($until ?? PHP_INT_MAX, NOW + OFFLINE_SECONDS));
            $proof['signature'][3] = $proof['signature'][3] === 'A' ? 'B' : 'A';
            denied(fn () => decodeClaims($proof, $public));
        }
    },
    'conversion counts a verified new Play term only once after expiry' => static function (): void {
        fixture(static function (Store $db, Admin $admin, Promotions $service): void {
            $user = device();
            $issued = NOW + 2 * SECONDS_PER_DAY;
            command($service, $user, 'redeem', code($admin, 'TESTCONVERT', ['days' => '1']));
            $rsa = openssl_pkey_new(['private_key_type' => OPENSSL_KEYTYPE_RSA, 'private_key_bits' => 2048]);
            $public = openssl_pkey_get_public(openssl_pkey_get_details($rsa)['key']);
            $claims = ['v' => 2, 'packageName' => 'pl.prawko.app', 'productId' => 'zdajko_premium',
                'status' => 'ENTITLED', 'installation' => $user[0], 'tokenHash' => hash('sha256', token()),
                'issuedAt' => $issued, 'expiresAt' => $issued + 3600, 'purchaseStartedAt' => NOW + 60];
            equal(command($service, $user, 'conversion', ['playProof' => signClaims($claims, $rsa)], $issued, $public)['result'], 'NO_ATTRIBUTION');
            $claims['purchaseStartedAt'] = NOW + SECONDS_PER_DAY + 1;
            $verify = ['playProof' => signClaims($claims, $rsa)];
            equal(command($service, $user, 'conversion', $verify, $issued, $public)['result'], 'OK');
            equal(command($service, $user, 'conversion', $verify, $issued + 1, $public)['result'], 'OK');
            equal($db->value('SELECT COUNT(*) FROM conversions'), 1);
            equal($admin->campaigns()[0]['paid'], 1);
        });
    },
    'two separate processes race for the last redemption inside SQLite' => static function (): void {
        fixture(static function (Store $db, Admin $admin, Promotions $service, string $file, string $dir): void {
            $input = code($admin, 'TESTRACE');
            $children = [];
            for ($i = 0; $i < 2; $i++) {
                $pid = pcntl_fork();
                if ($pid === -1) throw new RuntimeException('fork unavailable');
                if ($pid === 0) {
                    try {
                        while (!is_file($dir . '/start')) usleep(1000);
                        $active = new Promotions(new Store($file), HASH_KEY);
                        $result = command($active, device(), 'redeem', $input);
                        file_put_contents($dir . '/result-' . $i, $result['result']);
                        exit(0);
                    } catch (Throwable) { exit(1); }
                }
                $children[] = $pid;
            }
            touch($dir . '/start');
            foreach ($children as $pid) {
                pcntl_waitpid($pid, $status);
                equal(pcntl_wexitstatus($status), 0);
            }
            $statuses = [file_get_contents($dir . '/result-0'), file_get_contents($dir . '/result-1')];
            sort($statuses);
            equal($statuses, ['ACTIVATED', 'ALREADY_USED']);
            equal($db->value('SELECT activation_count FROM codes'), 1);
            equal($db->value('SELECT COUNT(*) FROM grants'), 1);
        });
    },
];

foreach ($tests as $name => $test) {
    $test();
    echo "OK $name\n";
}
echo count($tests) . " testów promocji przeszło.\n";
