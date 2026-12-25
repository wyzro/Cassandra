"""HTTP PO token provider for Cassandra.

Talks to a user-configured provider server:

    POST {base_url}/get_pot
    {"content_binding": "...", "client": "WEB", "context": "gvs",
     "is_authenticated": false, "bypass_cache": false}
    -> 200 {"po_token": "...", "expires_at": 1730000000}

    GET {base_url}/ping -> 200 {"status": "ok"}

Only the content binding, client, and context are sent. Proxy settings,
request headers, cookies, and source addresses from the download are
never forwarded, and tokens, bindings, and the provider address are
never logged. Every failure is reported as an expected provider error
so extraction can continue without a token.
"""

import ipaddress
import json
import re
import time
import urllib.error
import urllib.parse
import urllib.request

from yt_dlp.extractor.youtube.pot.provider import (
    PoTokenProvider,
    PoTokenProviderError,
    PoTokenProviderRejectedRequest,
    PoTokenResponse,
    register_provider,
)
from yt_dlp.extractor.youtube.pot.utils import get_webpo_content_binding

_MAX_RESPONSE_BYTES = 64 * 1024
_TIMEOUT_SECONDS = 10
_TOKEN_RE = re.compile(r'^[A-Za-z0-9._~%\-+/=]{8,4096}$')
_METADATA_HOSTS = frozenset({
    'metadata.google.internal',
    'metadata.google',
    'metadata',
})


def _is_loopback(host):
    if host == 'localhost' or host.endswith('.localhost'):
        return True
    try:
        return ipaddress.ip_address(host).is_loopback
    except ValueError:
        return False


def _is_blocked_address(host):
    if host in _METADATA_HOSTS:
        return True
    try:
        address = ipaddress.ip_address(host)
    except ValueError:
        return False
    return (
        address.is_link_local
        or address.is_unspecified
        or address in ipaddress.ip_network('0.0.0.0/8')
        or address == ipaddress.ip_address('fd00:ec2::254')
    )


def validate_base_url(value):
    """Return the normalized base URL, or None when it is not allowed.

    Plain HTTP is accepted only for loopback servers; anything else
    must be HTTPS. Credentials, query strings, and fragments are
    rejected, as are metadata and link-local addresses.
    """
    if not isinstance(value, str):
        return None
    url = value.strip()
    if not url or len(url) > 2048:
        return None
    if any(char.isspace() or ord(char) < 0x20 for char in url):
        return None
    # Commas, semicolons, and equals signs would break
    # extractor-argument parsing.
    if ',' in url or ';' in url or '=' in url:
        return None
    try:
        parsed = urllib.parse.urlsplit(url)
        port = parsed.port
    except ValueError:
        return None
    scheme = parsed.scheme.lower()
    if scheme not in ('http', 'https'):
        return None
    if parsed.username or parsed.password or parsed.query or parsed.fragment:
        return None
    host = (parsed.hostname or '').lower().rstrip('.')
    if not host:
        return None
    if port is not None and not 1 <= port <= 65535:
        return None
    # Reject obfuscated numeric hosts (hex, octal, single-number forms)
    # that ipaddress would not parse but a resolver might.
    if re.fullmatch(r'[0-9.]+', host):
        parts = host.split('.')
        if len(parts) != 4 or any(
            not part.isdigit() or int(part) > 255
            or (len(part) > 1 and part.startswith('0'))
            for part in parts
        ):
            return None
    elif host.startswith('0x'):
        return None
    if _is_blocked_address(host):
        return None
    if scheme == 'http' and not _is_loopback(host):
        return None
    path = parsed.path.rstrip('/')
    if '//' in path:
        return None
    netloc = host
    if ':' in host:  # IPv6 literal
        netloc = '[%s]' % host
    if port is not None:
        netloc = '%s:%d' % (netloc, port)
    return urllib.parse.urlunsplit((scheme, netloc, path, '', ''))


class _NoRedirectHandler(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def _post_json(url, payload):
    body = json.dumps(payload).encode('utf-8')
    request = urllib.request.Request(
        url,
        data=body,
        headers={
            'Content-Type': 'application/json',
            'Accept': 'application/json',
            'User-Agent': 'Cassandra PO token provider',
        },
        method='POST',
    )
    # An empty proxy mapping keeps environment proxies out of the
    # request; redirects are refused so the configured address is the
    # only server contacted.
    opener = urllib.request.build_opener(
        urllib.request.ProxyHandler({}),
        _NoRedirectHandler(),
    )
    with opener.open(request, timeout=_TIMEOUT_SECONDS) as response:
        if response.status != 200:
            raise PoTokenProviderError(
                'PO token provider returned an error status', expected=True)
        content_type = response.headers.get_content_type()
        if content_type not in ('application/json', 'text/plain'):
            raise PoTokenProviderError(
                'PO token provider returned an unexpected content type',
                expected=True)
        raw = response.read(_MAX_RESPONSE_BYTES + 1)
    if len(raw) > _MAX_RESPONSE_BYTES:
        raise PoTokenProviderError(
            'PO token provider response is too large', expected=True)
    try:
        decoded = json.loads(raw.decode('utf-8'))
    except (ValueError, UnicodeDecodeError):
        raise PoTokenProviderError(
            'PO token provider returned invalid JSON', expected=True) from None
    if not isinstance(decoded, dict):
        raise PoTokenProviderError(
            'PO token provider returned an unexpected response', expected=True)
    return decoded


@register_provider
class CassandraHttpPTP(PoTokenProvider):
    PROVIDER_VERSION = '1.0.0'
    PROVIDER_NAME = 'cassandra-http'

    # The configured server decides which clients and contexts it can
    # serve; unsupported requests fail as expected provider errors.
    _SUPPORTED_CLIENTS = None
    _SUPPORTED_CONTEXTS = None
    _SUPPORTED_EXTERNAL_REQUEST_FEATURES = ()

    def _base_url(self):
        values = self._configuration_arg('base_url', default=[])
        if not values:
            return None
        return validate_base_url(values[0])

    def is_available(self):
        # Configuration is read per request in _real_request_pot;
        # availability checks must stay cheap and side-effect free.
        return True

    def _real_request_pot(self, request):
        base_url = self._base_url()
        if base_url is None:
            raise PoTokenProviderRejectedRequest(
                'No valid PO token provider address is configured')
        try:
            content_binding = get_webpo_content_binding(request)
        except Exception:
            raise PoTokenProviderRejectedRequest(
                'This request has no content binding to send') from None
        if not isinstance(content_binding, str) or not content_binding \
                or len(content_binding) > 512 \
                or any(ord(char) < 0x20 for char in content_binding):
            raise PoTokenProviderRejectedRequest(
                'This request has no usable content binding')
        context = getattr(request, 'context', None)
        payload = {
            'content_binding': content_binding,
            'client': getattr(request, 'internal_client_name', '') or '',
            'context': getattr(context, 'value', '') or '',
            'is_authenticated': bool(getattr(request, 'is_authenticated', False)),
            'bypass_cache': bool(getattr(request, 'bypass_cache', False)),
        }
        self.logger.info('Requesting a PO token from the configured provider')
        try:
            decoded = _post_json(base_url + '/get_pot', payload)
        except PoTokenProviderError:
            raise
        except Exception:
            # Network and HTTP errors are expected for a user-run
            # server; details could contain the configured address.
            raise PoTokenProviderError(
                'Could not reach the PO token provider', expected=True) from None
        po_token = decoded.get('po_token')
        if not isinstance(po_token, str) or not _TOKEN_RE.match(po_token):
            raise PoTokenProviderError(
                'PO token provider returned an invalid token', expected=True)
        expires_at = decoded.get('expires_at')
        if expires_at is not None:
            now = int(time.time())
            if not isinstance(expires_at, int) or isinstance(expires_at, bool) \
                    or not now < expires_at <= now + 7 * 24 * 3600:
                raise PoTokenProviderError(
                    'PO token provider returned an invalid expiry',
                    expected=True)
        return PoTokenResponse(po_token=po_token, expires_at=expires_at)
