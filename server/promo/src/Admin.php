<?php

declare(strict_types=1);

namespace Zdajko\Promo;

use DateTimeImmutable;
use DateTimeZone;
use InvalidArgumentException;

const ADMIN_ZONE = 'Europe/Warsaw';

function textField(array $input, string $key, int $max, bool $required = false): string
{
    $value = $input[$key] ?? '';
    if (is_string($value)) {
        $value = trim($value);
        if (strlen($value) <= $max && preg_match('//u', $value) && (!$required || $value !== '')) return $value;
    }
    throw new InvalidArgumentException('Sprawdź pole „' . $key . '”.');
}

function integerField(array $input, string $name, int $min, int $max = PHP_INT_MAX, bool $optional = false): ?int
{
    $text = textField($input, $name, 20, !$optional);
    if ($text === '' && $optional) return null;
    $value = filter_var($text, FILTER_VALIDATE_INT, ['options' => ['min_range' => $min, 'max_range' => $max]]);
    if ($value === false) throw new InvalidArgumentException('Sprawdź liczbę w polu „' . $name . '”.');
    return $value;
}

function timeField(array $input, string $name): ?int
{
    $text = textField($input, $name, 16);
    if ($text === '') return null;
    $local = DateTimeImmutable::createFromFormat('!Y-m-d\TH:i', $text, new DateTimeZone(ADMIN_ZONE));
    if ($local === false || $local->format('Y-m-d\TH:i') !== $text || $local->getTimestamp() < 0) {
        throw new InvalidArgumentException('Sprawdź datę w polu „' . $name . '”.');
    }
    return $local->getTimestamp();
}

function durationField(array $input, int $now): ?int
{
    if (($input['duration'] ?? '') === 'lifetime') return null;
    return integerField($input, 'days', 1, intdiv(MAX_TIMESTAMP - $now, SECONDS_PER_DAY));
}

function codeStatus(array $row, int $now): string
{
    return match (true) {
        $row['archived_at'] !== null => 'Zarchiwizowany',
        !$row['active'] => 'Wyłączony',
        $row['ends_at'] !== null && $row['ends_at'] <= $now => 'Wygasły',
        $row['starts_at'] !== null && $row['starts_at'] > $now => 'Zaplanowany',
        $row['activation_limit'] !== null && $row['activation_count'] >= $row['activation_limit'] => 'Wyczerpany',
        default => 'Aktywny',
    };
}

final class Admin
{
    public function __construct(private Store $store, private string $hashKey) {}

    public function operator(int $id): ?array
    {
        return $this->store->row('SELECT id, username FROM admins WHERE id = ? AND active = 1', [$id]);
    }

    public function login(string $username, string $password, string $peer, int $now): ?int
    {
        $username = strtolower(trim($username));
        $limits = [['user:' . $username, 6], ['ip:' . $peer, 30]];
        if (!$this->store->transaction(fn () => consumeBudget($this->store, $this->hashKey, 'login', $limits, $now, 900))) {
            return null;
        }
        $account = $this->store->row('SELECT * FROM admins WHERE username = ?', [$username]);
        // Missing and disabled accounts use the same password-verification path.
        $hash = $account['password_hash'] ?? self::MissingAccountHash;
        if (!password_verify($password, $hash) || $account === null || !$account['active']) return null;
        $this->audit($account['id'], 'Logowanie', (string) $account['id'], '', $now);
        return $account['id'];
    }

    private const MissingAccountHash = '$argon2id$v=19$m=65536,t=4,p=1$Qm1qTFVpUVFTMHNtaFVjcA$gTP/Dto+ClbWH8vEaU5/gErnGR656onx00opFlE/Ak0';

    public function mutate(int $admin, string $action, array $input, int $now): array
    {
        return $this->store->transaction(function () use ($admin, $action, $input, $now): array {
            if ($this->operator($admin) === null) throw new InvalidArgumentException('Brak uprawnień administratora.');
            return match ($action) {
                'campaign' => $this->createCampaign($admin, $input, $now),
                'generate' => $this->createCodes($admin, $input, $now),
                'archive' => $this->archiveCampaign($admin, $input, $now),
                'toggle', 'limit' => $this->changeCode($admin, $action, $input, $now),
                'grant' => $this->grant($admin, $input, $now),
                'revoke' => $this->revoke($admin, $input, $now),
                default => throw new InvalidArgumentException('Nieznana operacja.'),
            };
        });
    }

    private function createCampaign(int $admin, array $input, int $now): array
    {
        $name = textField($input, 'campaign', 100, true);
        $insert = $this->store->query('INSERT OR IGNORE INTO campaigns (name, created_at) VALUES (?, ?)', [$name, $now]);
        if ($insert->rowCount() !== 1) throw new InvalidArgumentException('Kampania o tej nazwie już istnieje.');
        $id = (string) $this->store->value('SELECT last_insert_rowid()');
        $this->audit($admin, 'Utworzenie kampanii', $id, $name, $now);
        return ['message' => 'Dodano kampanię.'];
    }

    private function archiveCampaign(int $admin, array $input, int $now): array
    {
        $id = integerField($input, 'campaignId', 1);
        $update = $this->store->query('UPDATE campaigns SET archived_at = ? WHERE id = ? AND archived_at IS NULL', [$now, $id]);
        if ($update->rowCount() !== 1) throw new InvalidArgumentException('Kampania jest niedostępna.');
        $this->audit($admin, 'Archiwizacja kampanii', (string) $id, '', $now);
        return ['message' => 'Zarchiwizowano kampanię. Dotychczas przyznany dostęp działa zgodnie z terminem.'];
    }

    private function createCodes(int $admin, array $input, int $now): array
    {
        $campaign = integerField($input, 'campaignId', 1);
        if (!$this->store->value('SELECT 1 FROM campaigns WHERE id = ? AND archived_at IS NULL', [$campaign])) {
            throw new InvalidArgumentException('Wybierz aktywną kampanię.');
        }
        $days = durationField($input, $now);
        $quantity = integerField($input, 'quantity', 1, 1000);
        $custom = textField($input, 'code', 64);
        $limit = integerField($input, 'activationLimit', 1, optional: true);
        $start = timeField($input, 'startsAt');
        $end = timeField($input, 'endsAt');
        $note = textField($input, 'note', 500);
        if ($custom !== '' && $quantity !== 1) throw new InvalidArgumentException('Dla własnego kodu wybierz liczbę 1.');
        if ($end !== null && ($end <= $now || $start !== null && $start >= $end)) {
            throw new InvalidArgumentException('Zakończenie promocji musi być w przyszłości i po jej rozpoczęciu.');
        }
        if ($days !== null) periodEnd(max($now, $start ?? $now), $days);

        $plain = [];
        for ($i = 0; $i < $quantity; $i++) {
            $code = $custom === '' ? generateCode() : normalizeCode($custom);
            $digest = hmac($this->hashKey, 'code', $code);
            if ($this->store->value('SELECT 1 FROM codes WHERE digest = ?', [$digest])) {
                throw new InvalidArgumentException($custom === '' ? 'Wylosowany kod już istnieje. Ponów generowanie.' : 'Ten kod już istnieje.');
            }
            $this->store->query(
                'INSERT INTO codes(id,digest,masked,campaign_id,days,activation_limit,starts_at,ends_at,note,created_at)
                 VALUES (?,?,?,?,?,?,?,?,?,?)',
                [base64Url(random_bytes(16)), $digest, '••••-' . substr($code, -2), $campaign, $days, $limit, $start, $end, $note, $now],
            );
            $plain[] = $code;
        }
        $this->audit($admin, 'Generowanie kodów', (string) $campaign, (string) $quantity, $now);
        return ['message' => 'Kody gotowe do skopiowania.', 'codes' => $plain];
    }

    private function changeCode(int $admin, string $action, array $input, int $now): array
    {
        $id = textField($input, 'id', 22, true);
        $code = $this->store->row('SELECT * FROM codes WHERE id = ?', [$id]);
        if ($code === null) throw new InvalidArgumentException('Kod jest niedostępny.');
        if ($action === 'toggle') {
            $active = integerField($input, 'active', 0, 1);
            $this->store->query('UPDATE codes SET active = ? WHERE id = ?', [$active, $id]);
            $this->audit($admin, $active ? 'Włączenie kodu' : 'Wyłączenie kodu', $id, '', $now);
            return ['message' => $active ? 'Włączono kod.' : 'Wyłączono nowe aktywacje tego kodu.'];
        }
        $limit = integerField($input, 'activationLimit', max(1, $code['activation_count']), optional: true);
        $this->store->query('UPDATE codes SET activation_limit = ? WHERE id = ?', [$limit, $id]);
        $this->audit($admin, 'Zmiana limitu', $id, $limit === null ? 'Bez limitu' : (string) $limit, $now);
        return ['message' => 'Zapisano limit aktywacji.'];
    }

    private function grant(int $admin, array $input, int $now): array
    {
        $account = textField($input, 'account', 22, true);
        $note = textField($input, 'note', 500);
        if (!$this->store->value('SELECT 1 FROM accounts WHERE id = ?', [$account])) {
            throw new InvalidArgumentException('Konto o tym identyfikatorze jest niedostępne.');
        }
        $days = durationField($input, $now);
        $id = (new Promotions($this->store, $this->hashKey))->addGrant($account, $days, $now, administrator: $admin, note: $note);
        if ($id === null) throw new InvalidArgumentException('Użytkownik ma już dostęp bezterminowy.');
        $this->audit($admin, 'Przyznanie dostępu', $id, $days === null ? 'Bezterminowy' : "$days dni", $now);
        return ['message' => 'Zapisano dostęp promocyjny.', 'account' => $account];
    }

    private function revoke(int $admin, array $input, int $now): array
    {
        $id = textField($input, 'id', 22, true);
        if (($input['confirmed'] ?? null) !== '1') throw new InvalidArgumentException('Potwierdź unieważnienie.');
        $reason = textField($input, 'reason', 500, true);
        $account = (new Promotions($this->store, $this->hashKey))->revokeGrant($id, $admin, $now);
        $this->audit($admin, 'Unieważnienie dostępu', $id, $reason, $now);
        return ['message' => 'Unieważniono wybrane uprawnienie promocyjne.', 'account' => $account];
    }

    private function audit(int $admin, string $action, string $target, string $detail, int $now): void
    {
        $this->store->query(
            'INSERT INTO operator_log(admin_id, action, target, detail, created_at) VALUES (?, ?, ?, ?, ?)',
            [$admin, $action, $target, $detail, $now],
        );
    }

    public function campaigns(): array
    {
        return $this->store->query(
            'SELECT p.*, (SELECT COUNT(*) FROM codes c WHERE c.campaign_id = p.id) AS generated,
             (SELECT COALESCE(SUM(c.activation_count),0) FROM codes c WHERE c.campaign_id = p.id) AS activations,
             (SELECT COUNT(DISTINCT r.account_id) FROM redemptions r JOIN codes c ON c.id = r.code_id WHERE c.campaign_id = p.id) AS users,
             (SELECT COUNT(*) FROM conversions x JOIN codes c ON c.id = x.code_id WHERE c.campaign_id = p.id) AS paid
             FROM campaigns p ORDER BY p.archived_at IS NOT NULL, p.created_at DESC, p.id DESC',
        )->fetchAll();
    }

    public function dashboard(int $now): array
    {
        $today = (new DateTimeImmutable('@' . $now))->setTimezone(new DateTimeZone(ADMIN_ZONE))->setTime(0, 0);
        $chart = [];
        for ($i = 29; $i >= 0; $i--) {
            $day = $today->modify("-$i days");
            $chart[$day->format('d.m')] = $this->store->value(
                'SELECT COUNT(*) FROM redemptions WHERE created_at >= ? AND created_at < ?',
                [$day->getTimestamp(), $day->modify('+1 day')->getTimestamp()],
            );
        }
        return [
            'generated' => $this->store->value('SELECT COUNT(*) FROM codes'),
            'activeCodes' => $this->store->value(
                'SELECT COUNT(*) FROM codes c JOIN campaigns p ON p.id = c.campaign_id WHERE c.active = 1 AND p.archived_at IS NULL
                 AND (c.starts_at IS NULL OR c.starts_at <= ?) AND (c.ends_at IS NULL OR c.ends_at > ?)
                 AND (c.activation_limit IS NULL OR c.activation_count < c.activation_limit)', [$now, $now],
            ),
            'used' => $this->store->value('SELECT COUNT(*) FROM codes WHERE activation_count > 0'),
            'activeUsers' => $this->store->value(
                'SELECT COUNT(DISTINCT account_id) FROM grants WHERE revoked_at IS NULL AND starts_at <= ? AND (ends_at IS NULL OR ends_at > ?)',
                [$now, $now],
            ),
            'expired' => $this->store->value('SELECT COUNT(*) FROM grants WHERE revoked_at IS NULL AND ends_at <= ?', [$now]),
            'today' => end($chart),
            'week' => array_sum(array_slice($chart, -7)),
            'month' => array_sum($chart),
            'series' => $chart,
        ];
    }

    public function codes(string $search, string $status, int $now, int $page): array
    {
        $pattern = '%' . strtr($search, ['!' => '!!', '%' => '!%', '_' => '!_']) . '%';
        $statusFilter = match ($status) {
            'active' => ' AND c.active = 1 AND p.archived_at IS NULL AND (c.starts_at IS NULL OR c.starts_at <= ?) AND (c.ends_at IS NULL OR c.ends_at > ?) AND (c.activation_limit IS NULL OR c.activation_count < c.activation_limit)',
            'disabled' => ' AND (c.active = 0 OR p.archived_at IS NOT NULL)',
            'scheduled' => ' AND c.active = 1 AND p.archived_at IS NULL AND c.starts_at > ?',
            'expired' => ' AND c.ends_at <= ?',
            'exhausted' => ' AND c.activation_limit IS NOT NULL AND c.activation_count >= c.activation_limit',
            default => '',
        };
        $parameters = [$pattern, $pattern, $pattern];
        $times = match ($status) {
            'active' => [$now, $now],
            'scheduled', 'expired' => [$now],
            default => [],
        };
        return $this->store->query(
            "SELECT c.id,c.masked,c.created_at,c.starts_at,c.ends_at,c.days,c.activation_limit,c.activation_count,c.active,c.note,p.name,p.archived_at
             FROM codes c JOIN campaigns p ON p.id = c.campaign_id
             WHERE (c.id LIKE ? ESCAPE '!' OR c.masked LIKE ? ESCAPE '!' OR p.name LIKE ? ESCAPE '!')"
             . $statusFilter . ' ORDER BY c.created_at DESC,c.id DESC LIMIT 51 OFFSET ?',
            [...$parameters, ...$times, ($page - 1) * 50],
        )->fetchAll();
    }

    public function code(string $id): ?array
    {
        return $this->store->row('SELECT c.id,c.masked,c.note,c.activation_count,p.name FROM codes c JOIN campaigns p ON p.id=c.campaign_id WHERE c.id=?', [$id]);
    }

    public function history(string $code, int $page): array
    {
        return $this->store->query(
            'SELECT r.account_id,r.created_at,g.id,g.starts_at,g.ends_at,g.revoked_at
             FROM redemptions r JOIN grants g ON g.id=r.grant_id WHERE r.code_id=? ORDER BY r.created_at DESC,r.account_id LIMIT 51 OFFSET ?',
            [$code, ($page - 1) * 50],
        )->fetchAll();
    }

    public function grants(string $account, int $page): array
    {
        return $this->store->query(
            'SELECT g.*, c.masked, p.name FROM grants g LEFT JOIN codes c ON c.id = g.code_id
             LEFT JOIN campaigns p ON p.id = c.campaign_id WHERE g.account_id=? ORDER BY g.activated_at DESC,g.id DESC LIMIT 51 OFFSET ?',
            [$account, ($page - 1) * 50],
        )->fetchAll();
    }

    public function journal(int $page): array
    {
        return $this->store->query(
            'SELECT l.action,l.target,l.detail,l.created_at,a.username FROM operator_log l JOIN admins a ON a.id=l.admin_id
             ORDER BY l.id DESC LIMIT 51 OFFSET ?', [($page - 1) * 50],
        )->fetchAll();
    }
}
