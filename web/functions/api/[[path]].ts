export const BACKEND_ORIGIN = 'https://safora-api.onrender.com';

const HOP_BY_HOP_AND_SPOOFABLE_HEADERS = new Set([
  'host',
  'connection',
  'keep-alive',
  'proxy-authenticate',
  'proxy-authorization',
  'te',
  'trailer',
  'transfer-encoding',
  'upgrade',
  'content-length',
  'x-safora-client-ip',
  'x-safora-proxy-secret',
  'x-forwarded-for',
  'x-forwarded-host',
  'x-forwarded-proto',
  'x-real-ip',
]);

export interface ProxyEnv {
  PROXY_SHARED_SECRET?: string;
}

export interface PagesFunctionContext {
  request: Request;
  env: ProxyEnv;
}

function jsonError(status: number, code: string, message: string): Response {
  return new Response(JSON.stringify({ code, message, fields: {} }), {
    status,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
    },
  });
}

function buildUpstreamHeaders(incoming: Headers, proxySecret: string): Headers {
  const outgoing = new Headers();
  incoming.forEach((value, key) => {
    const lower = key.toLowerCase();
    if (lower.startsWith('cf-') || HOP_BY_HOP_AND_SPOOFABLE_HEADERS.has(lower)) {
      return;
    }
    outgoing.append(key, value);
  });

  // Always inject the server-side shared secret so the backend only trusts this proxy.
  outgoing.set('X-Safora-Proxy-Secret', proxySecret);

  const connectingIp = incoming.get('CF-Connecting-IP')?.trim();
  if (connectingIp) {
    outgoing.set('X-Safora-Client-IP', connectingIp);
  }

  return outgoing;
}

function buildDownstreamHeaders(upstream: Headers): Headers {
  const headers = new Headers();
  upstream.forEach((value, key) => {
    const lower = key.toLowerCase();
    if (lower === 'set-cookie' || lower === 'content-encoding' || lower === 'content-length') {
      return;
    }
    headers.append(key, value);
  });

  // Preserve every Set-Cookie header individually (safora_access, safora_refresh, XSRF-TOKEN).
  const getSetCookie = (upstream as Headers & { getSetCookie?: () => string[] }).getSetCookie;
  if (typeof getSetCookie === 'function') {
    for (const cookie of getSetCookie.call(upstream)) {
      headers.append('Set-Cookie', cookie);
    }
  } else {
    const rawCookie = upstream.get('set-cookie');
    if (rawCookie) {
      headers.append('Set-Cookie', rawCookie);
    }
  }

  return headers;
}

export async function handleProxyRequest(
  context: PagesFunctionContext,
  fetchImpl: typeof fetch = fetch,
): Promise<Response> {
  const secret = context.env.PROXY_SHARED_SECRET?.trim();
  if (!secret) {
    return jsonError(
      500,
      'PROXY_MISCONFIGURED',
      'The API proxy is not configured. Please contact support.',
    );
  }

  const incomingUrl = new URL(context.request.url);
  if (!incomingUrl.pathname.startsWith('/api/')) {
    return jsonError(404, 'NOT_FOUND', 'Route not found.');
  }

  const upstreamUrl = new URL(`${incomingUrl.pathname}${incomingUrl.search}`, BACKEND_ORIGIN);
  const method = context.request.method.toUpperCase();
  const hasBody = method !== 'GET' && method !== 'HEAD';

  let upstreamResponse: Response;
  try {
    upstreamResponse = await fetchImpl(upstreamUrl.toString(), {
      method,
      headers: buildUpstreamHeaders(context.request.headers, secret),
      body: hasBody ? context.request.body : undefined,
      redirect: 'manual',
    });
  } catch {
    return jsonError(
      503,
      'SERVER_WAKING_UP',
      'Our server is waking up. Please wait a moment and try again.',
    );
  }

  if (upstreamResponse.status === 502 || upstreamResponse.status === 504) {
    return jsonError(
      503,
      'SERVER_WAKING_UP',
      'Our server is waking up. Please wait a moment and try again.',
    );
  }

  return new Response(upstreamResponse.body, {
    status: upstreamResponse.status,
    statusText: upstreamResponse.statusText,
    headers: buildDownstreamHeaders(upstreamResponse.headers),
  });
}

export const onRequest = (context: PagesFunctionContext): Promise<Response> =>
  handleProxyRequest(context);
