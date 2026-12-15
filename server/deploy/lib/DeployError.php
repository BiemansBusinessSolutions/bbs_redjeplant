<?php
declare(strict_types=1);

/** A refused or failed deploy step. The code is the HTTP status the hook answers with. */
final class DeployError extends RuntimeException
{
}
