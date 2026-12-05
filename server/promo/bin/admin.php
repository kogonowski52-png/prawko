<?php

declare(strict_types=1);

namespace Zdajko\Promo;

use Throwable;

if (PHP_SAPI !== 'cli') {
    http_response_code(404);
    exit;
}
require_once dirname(__DIR__) . '/src/bootstrap.php';
try {
    $action = $argv[1] ?? '';
    $username = strtolower($argv[2] ?? '');
    if (!in_array($action, ['add', 'disable'], true) || !preg_match('/\A[a-z0-9._-]{3,48}\z/', $username)) {
        throw new \InvalidArgumentException('Użycie: php bin/admin.php add|disable login. Dla add podaj hasło w stdin.');
    }
    $store = promoStore($action === 'add');
    if ($action === 'disable') {
        $count = $store->query('UPDATE admins SET active = 0 WHERE username = ? AND active = 1', [$username])->rowCount();
        if ($count !== 1) throw new \InvalidArgumentException('Brak aktywnego operatora.');
        echo "Zablokowano konto administratora.\n";
        exit;
    }
    $line = fgets(STDIN, 130);
    $password = $line === false ? '' : rtrim($line, "\r\n");
    if (strlen($password) < 16 || strlen($password) > 128 || str_contains($password, "\0")) {
        throw new \InvalidArgumentException('Zdefiniuj hasło długości 16–128 bajtów.');
    }
    $hash = password_hash($password, PASSWORD_ARGON2ID);
    if ($store->query('INSERT OR IGNORE INTO admins (username,password_hash) VALUES (?,?)', [$username, $hash])->rowCount() !== 1) {
        throw new \InvalidArgumentException('Operator o tym loginie już istnieje.');
    }
    echo "Utworzono administratora.\n";
} catch (\InvalidArgumentException $error) {
    fwrite(STDERR, $error->getMessage() . PHP_EOL);
    exit(2);
} catch (Throwable) {
    fwrite(STDERR, "Nie można skonfigurować administratora. Sprawdź prywatny katalog i moduły PHP.\n");
    exit(2);
}
