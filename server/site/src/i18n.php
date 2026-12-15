<?php
declare(strict_types=1);

/** The placeholder page's texts. User-facing text lives in i18n files, Dutch first (AGENTS.md rule 1). */
function rjp_texts(string $locale = 'nl'): array
{
    $file = __DIR__ . "/i18n/$locale.json";
    $texts = json_decode((string) file_get_contents($file), true);
    return is_array($texts) ? $texts : [];
}
