<?php
// An answer other than 200: the HTTP status and a code the apps can act on. Never holds details of the server.
declare(strict_types=1);

final class ApiError extends Exception
{
    public function __construct(public readonly int $status, public readonly string $error)
    {
        parent::__construct($error, $status);
    }
}
