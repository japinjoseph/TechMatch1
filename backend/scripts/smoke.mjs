const base = process.env.BASE_URL || 'http://localhost:3000';
const results = [];

function check(name, ok, detail = '') {
  results.push({ name, ok });
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${detail ? ` ${detail}` : ''}`);
}

async function api(path, options = {}) {
  const { method = 'GET', token, body, headers = {} } = options;
  const response = await fetch(base + path, {
    method,
    headers: {
      ...(body ? { 'content-type': 'application/json' } : {}),
      ...(token ? { authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  let data = null;
  try {
    data = await response.json();
  } catch {}
  return { status: response.status, data, headers: response.headers };
}

async function register(phone, name, role) {
  const response = await api('/api/auth/register', {
    method: 'POST',
    body: { phone, name, role, password: 'smoke-password-123' },
  });
  if (response.status !== 201) throw new Error(`register failed: ${JSON.stringify(response.data)}`);
  return response.data.token;
}

async function main() {
  const health = await api('/health');
  check('health', health.status === 200, `status=${health.status}`);
  check(
    'security headers',
    health.headers.get('x-content-type-options') === 'nosniff' &&
      health.headers.get('x-frame-options') === 'DENY',
    `x-content-type-options=${health.headers.get('x-content-type-options')}`
  );

  const cors = await api('/health', { headers: { Origin: 'http://evil.example' } });
  check('cors allowlist', cors.status === 403, `status=${cors.status}`);

  const oversized = await api('/api/auth/request-otp', {
    method: 'POST',
    body: { phone: 'x'.repeat(300000) },
  });
  check('body limit', oversized.status === 413, `status=${oversized.status}`);

  const unique = Date.now();
  const homeownerPhone = `smoke-${unique}-h1`;
  const homeowner = await register(homeownerPhone, 'Smoke Homeowner', 'homeowner');
  const otherHomeowner = await register(`smoke-${unique}-h2`, 'Other Homeowner', 'homeowner');
  const technician = await register(`smoke-${unique}-t1`, 'Smoke Technician', 'technician');

  const resetRequest = await api('/api/auth/password-reset/request', {
    method: 'POST',
    body: { phone: homeownerPhone },
  });
  check('password reset code sent', resetRequest.status === 200, `status=${resetRequest.status}`);
  if (resetRequest.data?.code) {
    const resetLogin = await api('/api/auth/password-reset/verify', {
      method: 'POST',
      body: { phone: homeownerPhone, code: resetRequest.data.code },
    });
    check(
      'password reset code signs in',
      resetLogin.status === 200 && !!resetLogin.data?.token,
      `status=${resetLogin.status}`
    );
  }

  const created = await api('/api/requests', {
    method: 'POST',
    token: homeowner,
    body: {
      category: 'electrical',
      title: 'Smoke test request',
      description: 'Smoke test description',
      address: 'Test address',
    },
  });
  check('create request', created.status === 201, `status=${created.status}`);
  const requestId = created.data?.id;
  if (!requestId) throw new Error('request id missing');

  const ownerView = await api(`/api/requests/${requestId}`, { token: homeowner });
  check('owner can view request', ownerView.status === 200, `status=${ownerView.status}`);

  const foreignView = await api(`/api/requests/${requestId}`, { token: otherHomeowner });
  check('foreign homeowner denied request', foreignView.status === 403, `status=${foreignView.status}`);

  const techView = await api(`/api/requests/${requestId}`, { token: technician });
  check('technician can discover request', techView.status === 200, `status=${techView.status}`);

  const comment = await api(`/api/requests/${requestId}/comments`, {
    method: 'POST',
    token: technician,
    body: { body: 'I can inspect this.' },
  });
  check('technician can comment', comment.status === 201, `status=${comment.status}`);

  const foreignComments = await api(`/api/requests/${requestId}/comments`, {
    token: otherHomeowner,
  });
  check('foreign homeowner denied comments', foreignComments.status === 403, `status=${foreignComments.status}`);

  const bid = await api('/api/bids', {
    method: 'POST',
    token: technician,
    body: { request_id: requestId, amount: 1234, note: 'Smoke bid' },
  });
  check('technician can bid', bid.status === 201, `status=${bid.status}`);

  const foreignBids = await api(`/api/requests/${requestId}/bids`, { token: otherHomeowner });
  check(
    'foreign homeowner cannot see bids',
    foreignBids.status === 200 && Array.isArray(foreignBids.data) && foreignBids.data.length === 0,
    `status=${foreignBids.status} count=${foreignBids.data?.length}`
  );

  const accepted = await api(`/api/bids/${bid.data?.id}/accept`, {
    method: 'POST',
    token: homeowner,
  });
  check('owner can accept bid', accepted.status === 200, `status=${accepted.status}`);
  const jobId = accepted.data?.job?.id;

  if (jobId) {
    const jobOwner = await api(`/api/jobs/${jobId}`, { token: homeowner });
    check('job party can view job', jobOwner.status === 200, `status=${jobOwner.status}`);
    const jobForeign = await api(`/api/jobs/${jobId}`, { token: otherHomeowner });
    check('foreign user denied job', jobForeign.status === 403, `status=${jobForeign.status}`);
  }

  const sharedToken = `device-${unique}`;
  const deviceRegister = await api('/api/devices/register', {
    method: 'POST',
    token: technician,
    body: { token: sharedToken },
  });
  check('device token register', deviceRegister.status === 200, `status=${deviceRegister.status}`);
  const deviceHijack = await api('/api/devices/register', {
    method: 'POST',
    token: homeowner,
    body: { token: sharedToken },
  });
  check('device token hijack denied', deviceHijack.status === 409, `status=${deviceHijack.status}`);

  const failed = results.filter((result) => !result.ok);
  console.log(`\n${results.length - failed.length}/${results.length} checks passed`);
  if (failed.length) process.exit(1);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
