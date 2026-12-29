import { describe, expect, it, vi } from 'vitest';
import { BACKEND_ORIGIN, handleProxyRequest } from '../../functions/api/[[path]]';

describe('Cloudflare Pages Function proxy', () => {
  it('fails closed with 500 when PROXY_SHARED_SECRET is missing', async () => {
    const fetchSpy = vi.fn<typeof fetch>();
    const res = await handleProxyRequest(
      {
        request: new Request('https://safora.pages.dev/api/v1/users/me'),
        env: {},
      },
      fetchSpy,
    );

    expect(res.status).toBe(500);
    expect(await res.json()).toMatchObject({ code: 'PROXY_MISCONFIGURED' });
    expect(fetchSpy).not.toHaveBeenCalled();
  });

  it('forwards to fixed Render origin, strips spoofed headers, sets client IP & secret, and preserves Origin', async () => {
    let capturedUrl = '';
    let capturedHeaders = new Headers();
    const fetchSpy = vi.fn<typeof fetch>(async (input, init) => {
      capturedUrl = String(input);
      capturedHeaders = new Headers(init?.headers);
      const responseHeaders = new Headers({ 'Content-Type': 'application/json' });
      responseHeaders.append('Set-Cookie', 'safora_access=a1; HttpOnly; Secure; SameSite=Lax; Path=/api/v1');
      responseHeaders.append('Set-Cookie', 'safora_refresh=r1; HttpOnly; Secure; SameSite=Lax; Path=/api/v1/auth');
      return new Response(JSON.stringify({ ok: true }), { status: 200, headers: responseHeaders });
    });

    const req = new Request('https://safora.pages.dev/api/v1/auth/login?foo=bar', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Origin: 'https://safora.pages.dev',
        'CF-Connecting-IP': '203.0.113.42',
        'X-Safora-Client-IP': '1.2.3.4',
        'X-Safora-Proxy-Secret': 'spoofed-secret',
        'X-Forwarded-For': '9.9.9.9',
      },
      body: JSON.stringify({ identifier: '9876543210', password: 'pw', clientType: 'WEB' }),
    });

    const res = await handleProxyRequest({ request: req, env: { PROXY_SHARED_SECRET: 'real-secret' } }, fetchSpy);

    expect(res.status).toBe(200);
    expect(capturedUrl).toBe(`${BACKEND_ORIGIN}/api/v1/auth/login?foo=bar`);
    expect(capturedHeaders.get('X-Safora-Proxy-Secret')).toBe('real-secret');
    expect(capturedHeaders.get('X-Safora-Client-IP')).toBe('203.0.113.42');
    expect(capturedHeaders.get('X-Forwarded-For')).toBeNull();
    expect(capturedHeaders.get('CF-Connecting-IP')).toBeNull();
    expect(capturedHeaders.get('Origin')).toBe('https://safora.pages.dev');

    const getSetCookie = (res.headers as Headers & { getSetCookie?: () => string[] }).getSetCookie;
    if (typeof getSetCookie === 'function') {
      expect(getSetCookie.call(res.headers)).toHaveLength(2);
    } else {
      expect(res.headers.get('set-cookie')).toContain('safora_access=a1');
      expect(res.headers.get('set-cookie')).toContain('safora_refresh=r1');
    }
  });

  it('maps upstream network failure and 502/504 to friendly 503 SERVER_WAKING_UP', async () => {
    const netFail = vi.fn<typeof fetch>(async () => {
      throw new TypeError('fetch failed');
    });
    const res1 = await handleProxyRequest(
      {
        request: new Request('https://safora.pages.dev/api/v1/health/live'),
        env: { PROXY_SHARED_SECRET: 'real-secret' },
      },
      netFail,
    );
    expect(res1.status).toBe(503);
    expect(await res1.json()).toMatchObject({ code: 'SERVER_WAKING_UP' });

    const badGateway = vi.fn<typeof fetch>(async () => new Response('Bad Gateway', { status: 502 }));
    const res2 = await handleProxyRequest(
      {
        request: new Request('https://safora.pages.dev/api/v1/health/live'),
        env: { PROXY_SHARED_SECRET: 'real-secret' },
      },
      badGateway,
    );
    expect(res2.status).toBe(503);
    expect(await res2.json()).toMatchObject({ code: 'SERVER_WAKING_UP' });
  });
});
