<?php

declare(strict_types=1);

namespace Zdajko\Promo;

use InvalidArgumentException;
use Throwable;

require_once dirname(__DIR__) . '/src/bootstrap.php';
require_once dirname(__DIR__) . '/src/Admin.php';
require_once dirname(__DIR__) . '/src/Views.php';

ini_set('display_errors', '0');
umask(0077);
date_default_timezone_set(ADMIN_ZONE);
header('Content-Type: text/html; charset=utf-8');
header('Cache-Control: no-store');
header('Referrer-Policy: no-referrer');
header('X-Content-Type-Options: nosniff');
header("Content-Security-Policy: default-src 'self'; script-src 'self'; style-src 'self'; frame-ancestors 'none'; form-action 'self'; base-uri 'none'; object-src 'none'");
header('X-Frame-Options: DENY');

function redirect(string $view, array $parameters = []): never
{
    header('Location: ' . linkTo($view, $parameters), true, 303);
    exit;
}

if (!httpsRequest()) {
    http_response_code(400);
    echo 'Panel administratora wymaga HTTPS.';
    exit;
}
$method = $_SERVER['REQUEST_METHOD'] ?? '';
if (!in_array($method, ['GET', 'POST'], true)) {
    header('Allow: GET, POST');
    http_response_code(405);
    exit;
}

try {
    $directory = privatePath('ZDAJKO_PROMO_DIR', directory: true) . '/sessions';
    if (is_link($directory) || (!is_dir($directory) && !mkdir($directory, 0700) && !is_dir($directory))) {
        throw new \RuntimeException('Session storage unavailable.');
    }
    ini_set('session.use_strict_mode', '1');
    ini_set('session.use_only_cookies', '1');
    ini_set('session.gc_maxlifetime', '28800');
    session_name('__Host-ZdajkoAdmin');
    session_save_path($directory);
    session_set_cookie_params(['lifetime' => 0, 'path' => '/', 'secure' => true, 'httponly' => true, 'samesite' => 'Strict']);
    if (!session_start()) throw new \RuntimeException('Session unavailable.');

    $store = promoStore();
    $admin = new Admin($store, promoHashKey());
    $now = time();
    $operator = isset($_SESSION['adminId']) &&
        $now - ($_SESSION['seenAt'] ?? 0) <= 1800 && $now - ($_SESSION['startedAt'] ?? 0) <= 28800
        ? $admin->operator($_SESSION['adminId']) : null;

    if ($operator === null && isset($_SESSION['adminId'])) {
        $_SESSION = [];
        session_regenerate_id(true);
    }
    $csrf = $_SESSION['csrf'] ??= base64Url(random_bytes(32));
    $action = $method === 'POST' && is_string($_POST['action'] ?? null) ? $_POST['action'] : '';
    $message = $_SESSION['message'] ?? null;
    unset($_SESSION['message']);
    $problem = null;
    $generated = [];
    if ($method === 'POST') {
        if ((int) ($_SERVER['CONTENT_LENGTH'] ?? 0) > 16384 ||
            !is_string($_POST['csrf'] ?? null) || !hash_equals($csrf, $_POST['csrf'])) {
            http_response_code(403);
            $problem = 'Sesja formularza wygasła. Odśwież stronę i spróbuj ponownie.';
        } elseif ($operator === null && $action === 'login') {
            $username = is_string($_POST['username'] ?? null) ? substr($_POST['username'], 0, 100) : '';
            $password = is_string($_POST['password'] ?? null) ? $_POST['password'] : '';
            $id = strlen($password) <= 128 ? $admin->login($username, $password, $_SERVER['REMOTE_ADDR'] ?? '', $now) : null;
            if ($id === null) {
                http_response_code(401);
                $problem = 'Nie udało się zalogować. Sprawdź dane lub spróbuj później.';
            } else {
                session_regenerate_id(true);
                $_SESSION = ['adminId' => $id, 'startedAt' => $now, 'seenAt' => $now, 'csrf' => base64Url(random_bytes(32))];
                redirect('dashboard');
            }
        } elseif ($operator === null) {
            http_response_code(403);
        } elseif ($action === 'logout') {
            $_SESSION = [];
            session_destroy();
            setcookie(session_name(), '', ['expires' => 1, 'path' => '/', 'secure' => true, 'httponly' => true, 'samesite' => 'Strict']);
            redirect('dashboard');
        } else {
            try {
                $result = $admin->mutate($operator['id'], $action, $_POST, $now);
                $message = $result['message'];
                $generated = $result['codes'] ?? [];
                $csrf = $_SESSION['csrf'] = base64Url(random_bytes(32));
                if (!$generated) {
                    $_SESSION['message'] = $message;
                    match ($action) {
                        'campaign', 'archive' => redirect('campaigns'),
                        'grant', 'revoke' => redirect('access', ['account' => $result['account']]),
                        default => redirect('codes'),
                    };
                }
            } catch (InvalidArgumentException $error) {
                http_response_code(422);
                $problem = $error->getMessage();
            }
        }
    }

    if ($operator === null) {
        loginPage($csrf, $problem);
        exit;
    }
    $_SESSION['seenAt'] = $now;
    session_write_close();
    $view = is_string($_GET['view'] ?? null) ? $_GET['view'] : 'dashboard';
    $titles = ['dashboard' => 'Przegląd promocji', 'generate' => 'Generator kodów', 'codes' => 'Kody promocyjne',
        'campaigns' => 'Kampanie', 'access' => 'Uprawnienia', 'history' => 'Historia aktywacji', 'audit' => 'Dziennik operacji'];
    if (!isset($titles[$view])) redirect('dashboard');
    $page = filter_var($_GET['page'] ?? 1, FILTER_VALIDATE_INT, ['options' => ['min_range' => 1, 'max_range' => 100000]]) ?: 1;
    panelStart($titles[$view], $view, $operator['username'], $csrf);
    notice($problem, true);
    notice($message);
    switch ($view) {
        case 'dashboard':
            dashboardView($admin->dashboard($now), $admin->campaigns());
            break;
        case 'generate':
            generatorView($admin->campaigns(), $csrf, $generated);
            break;
        case 'campaigns':
            campaignView($admin->campaigns(), $csrf);
            break;
        case 'codes':
            $query = is_string($_GET['q'] ?? null) ? substr($_GET['q'], 0, 100) : '';
            $filter = is_string($_GET['status'] ?? null) ? substr($_GET['status'], 0, 14) : '';
            codesView($admin->codes($query, $filter, $now, $page), $query, $filter, $csrf, $now, $page);
            break;
        case 'history':
            $id = accountFormat($_GET['id'] ?? null) ? $_GET['id'] : '';
            historyView($admin->code($id), $admin->history($id, $page), $page);
            break;
        case 'access':
            $account = accountFormat($_GET['account'] ?? null) ? $_GET['account'] : '';
            $known = $account !== '' && (bool) $store->value('SELECT 1 FROM accounts WHERE id = ?', [$account]);
            accessView($account, $known, $known ? $admin->grants($account, $page) : [], $csrf, $page, $now);
            break;
        case 'audit':
            journalView($admin->journal($page), $page);
            break;
    }
    panelEnd();
} catch (Throwable) {
    if (!headers_sent()) http_response_code(503);
    echo '<p>Panel jest chwilowo niedostępny.</p>';
}
