<?php

declare(strict_types=1);

namespace Zdajko\Promo;

use PDO;
use PDOStatement;
use RuntimeException;
use Throwable;

final class Store
{
    private PDO $db;

    public function __construct(string $filename, bool $initialize = false)
    {
        if (!$initialize && !is_file($filename)) {
            throw new RuntimeException('Run the administrator setup first.');
        }

        $previousMask = umask(0077);
        try {
            $this->db = new PDO('sqlite:' . $filename, null, null, [
                PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
                PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
            ]);
            $this->db->exec('PRAGMA foreign_keys = ON');
            $this->db->exec('PRAGMA busy_timeout = 5000');
            if ($initialize) {
                $this->db->exec('PRAGMA journal_mode = WAL');
                $this->transaction(function (): void {
                    if ((int) $this->value('PRAGMA user_version') === 0) {
                        $schema = file_get_contents(__DIR__ . '/schema.sql');
                        if ($schema === false) throw new RuntimeException('Schema unavailable.');
                        $this->db->exec($schema);
                    }
                });
            }
            if ((int) $this->value('PRAGMA user_version') !== 1) {
                throw new RuntimeException('Unsupported promo database schema.');
            }
        } finally {
            umask($previousMask);
        }
    }

    public function transaction(callable $work): mixed
    {
        $this->db->exec('BEGIN IMMEDIATE');
        try {
            $result = $work();
            $this->db->exec('COMMIT');
            return $result;
        } catch (Throwable $error) {
            $this->db->exec('ROLLBACK');
            throw $error;
        }
    }

    public function query(string $sql, array $parameters = []): PDOStatement
    {
        $query = $this->db->prepare($sql);
        foreach (array_values($parameters) as $position => $value) {
            $type = match (true) {
                is_int($value) => PDO::PARAM_INT,
                $value === null => PDO::PARAM_NULL,
                default => PDO::PARAM_STR,
            };
            $query->bindValue($position + 1, $value, $type);
        }
        $query->execute();
        return $query;
    }

    public function row(string $sql, array $parameters = []): ?array
    {
        return $this->query($sql, $parameters)->fetch() ?: null;
    }

    public function value(string $sql, array $parameters = []): mixed
    {
        return $this->query($sql, $parameters)->fetchColumn();
    }
}
