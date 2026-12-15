<?php
// Copied to ~/sites/redjeplant.nl/.deploy/config.php by scripts/setup-deploy.sh.
// Public values only: which GitHub workflow may deploy. No secrets belong here.
declare(strict_types=1);

$repo = 'BiemansBusinessSolutions/bbs_redjeplant';

return [
    'repo' => $repo,
    'expect' => [
        'iss' => 'https://token.actions.githubusercontent.com',
        'aud' => 'https://redjeplant.nl/deploy-hook',
        // Numeric ids survive a rename of the repository or organisation; names do not.
        'repository_id' => '1497529178',
        'repository_owner_id' => '357841332',
        'ref' => 'refs/heads/main',
        'environment' => 'production',
        'job_workflow_ref' => "$repo/.github/workflows/deploy.yml@refs/heads/main",
        'event_names' => ['push', 'workflow_dispatch'],
    ],
];
