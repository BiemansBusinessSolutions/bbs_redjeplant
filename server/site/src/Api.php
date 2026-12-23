<?php
// What every API endpoint shares: reading a request, and answering in JSON.
declare(strict_types=1);

spl_autoload_register(static function (string $class): void {
    $file = __DIR__ . "/$class.php";
    if (preg_match('/^[A-Za-z]+$/D', $class) === 1 && is_file($file)) {
        require $file;
    }
});

final class Api
{
    /**
     * Runs an endpoint and sends its answer: an array becomes JSON, null means that $fn sent the body itself.
     * @param callable(string $method, string $path): ?array<string, mixed> $fn
     */
    public static function run(callable $fn): void
    {
        ini_set('display_errors', '0');
        header('Cache-Control: no-store');
        header('X-Robots-Tag: noindex');
        header('X-Content-Type-Options: nosniff');
        try {
            $path = (string) parse_url((string) ($_SERVER['REQUEST_URI'] ?? ''), PHP_URL_PATH);
            $body = $fn((string) ($_SERVER['REQUEST_METHOD'] ?? 'GET'), $path);
        } catch (ApiError $e) {
            http_response_code($e->status);
            $body = ['error' => $e->error];
        } catch (Throwable $e) {
            // The message can hold data of the request, so only the place goes to the log.
            error_log(sprintf('api: %s (%s) at %s:%d', get_class($e), $e->getCode(), basename($e->getFile()), $e->getLine()));
            http_response_code(500);
            $body = ['error' => 'server_error'];
        }
        if ($body !== null) {
            header('Content-Type: application/json');
            echo json_encode($body, JSON_THROW_ON_ERROR | JSON_UNESCAPED_SLASHES), "\n";
        }
    }

    /** The request body, at most $max bytes. */
    public static function body(int $max): string
    {
        if ((int) ($_SERVER['CONTENT_LENGTH'] ?? 0) > $max) {
            throw new ApiError(413, 'too_large');
        }
        $body = (string) file_get_contents('php://input', false, null, 0, $max + 1);
        if (strlen($body) > $max) {
            throw new ApiError(413, 'too_large');
        }
        return $body;
    }

    /** @return array<string, mixed> the request body as a JSON object */
    public static function json(int $max): array
    {
        $data = json_decode(self::body($max), true, 8);
        if (!is_array($data) || ($data !== [] && array_is_list($data))) {
            throw new ApiError(400, 'bad_request');
        }
        return $data;
    }
}
