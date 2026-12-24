// Adds (once) the Cloudflare custom rules that let requests from programs past challenges, which only a browser can
// solve: GitHub's POST /deploy-hook, and sync and billing for the apps and the payment providers. All of those
// authenticate every request themselves, so skipping bot checks there is safe.
//   CF_TOKEN=... node scripts/cloudflare-deploy-rule.mjs <zone name>
const zoneName = process.argv[2];
const token = process.env.CF_TOKEN;
if (!zoneName || !token) {
  console.error('usage: CF_TOKEN=... node scripts/cloudflare-deploy-rule.mjs <zone name>');
  process.exit(1);
}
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

const skip = (ref, description, expression) => ({
  ref,
  description,
  expression,
  action: 'skip',
  action_parameters: { ruleset: 'current', products: ['bic', 'securityLevel', 'uaBlock', 'zoneLockdown', 'hot'] },
  enabled: true,
});
const wanted = [
  skip(
    'rjp_deploy_hook_skip',
    'Deploy hook: GitHub Actions POST, authenticated by the hook itself (OIDC)',
    '(http.request.uri.path eq "/deploy-hook" and http.request.method eq "POST")',
  ),
  skip(
    'rjp_api_skip',
    'Sync and billing: apps and payment providers, authenticated by the API itself',
    '(starts_with(http.request.uri.path, "/v1/sync/") or starts_with(http.request.uri.path, "/v1/billing/"))',
  ),
];

const phase = `/zones/${zoneId}/rulesets/phases/http_request_firewall_custom/entrypoint`;
const entry = await api('GET', phase);
if (entry.status === 404) {
  report(await api('PUT', phase, { rules: wanted }), 'created the custom rules');
} else if (entry.json.success) {
  const present = (entry.json.result.rules ?? []).map((r) => r.ref);
  for (const rule of wanted) {
    if (present.includes(rule.ref)) {
      console.log(`${rule.ref} is already present`);
    } else {
      // Insert first, so it applies before any other custom rule.
      const path = `/zones/${zoneId}/rulesets/${entry.json.result.id}/rules`;
      report(await api('POST', path, { ...rule, position: { index: 1 } }), `added ${rule.ref}`);
    }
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
