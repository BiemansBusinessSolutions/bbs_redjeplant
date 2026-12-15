// Adds (once) a Cloudflare custom rule that lets GitHub's POST /deploy-hook past challenges.
// The hook authenticates every request itself (GitHub OIDC), so skipping bot checks there is safe.
//   CF_TOKEN=... node scripts/cloudflare-deploy-rule.mjs <zone name>
const zoneName = process.argv[2];
const token = process.env.CF_TOKEN;
if (!zoneName || !token) {
  console.error('usage: CF_TOKEN=... node scripts/cloudflare-deploy-rule.mjs <zone name>');
  process.exit(1);
}
const REF = 'rjp_deploy_hook_skip';
const api = async (method, path, body) => {
  const response = await fetch(`https://api.cloudflare.com/client/v4${path}`, {
    method,
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const json = await response.json();
  return { status: response.status, json };
};

const zones = await api('GET', `/zones?name=${encodeURIComponent(zoneName)}`);
const zoneId = zones.json.result?.[0]?.id;
if (!zoneId) {
  console.error(`zone ${zoneName} not found (HTTP ${zones.status})`);
  process.exit(1);
}

const rule = {
  ref: REF,
  description: 'Deploy hook: GitHub Actions POST, authenticated by the hook itself (OIDC)',
  expression: '(http.request.uri.path eq "/deploy-hook" and http.request.method eq "POST")',
  action: 'skip',
  action_parameters: { ruleset: 'current', products: ['bic', 'securityLevel', 'uaBlock', 'zoneLockdown', 'hot'] },
  enabled: true,
};

const phase = `/zones/${zoneId}/rulesets/phases/http_request_firewall_custom/entrypoint`;
const entry = await api('GET', phase);
if (entry.status === 404) {
  const created = await api('PUT', phase, { rules: [rule] });
  report(created, 'created the custom-rules entrypoint with the skip rule');
} else if (entry.json.success) {
  const rules = entry.json.result.rules ?? [];
  if (rules.some((r) => r.ref === REF)) {
    console.log('skip rule already present');
  } else {
    // Insert first, so it applies before any other custom rule.
    const added = await api('POST', `/zones/${zoneId}/rulesets/${entry.json.result.id}/rules`, { ...rule, position: { index: 1 } });
    report(added, 'added the skip rule');
  }
} else {
  report(entry, 'read the custom rules');
}

function report({ status, json }, what) {
  if (json.success) {
    console.log(what);
  } else {
    console.error(`could not ${what}: HTTP ${status} ${JSON.stringify(json.errors)}`);
    process.exitCode = 1;
  }
}
