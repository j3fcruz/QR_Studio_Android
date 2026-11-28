# QR Shield reference backend: Web Risk proxy

A small proxy that holds a Google Web Risk API key so the key never ships inside the Android app. The app (online build) can be pointed at it in QR Shield settings (mode "My proxy").
This is a **reference implementation**: it has not been deployed, load-tested or security-audited, and it is **not part of the app's Gradle build**.

```
GET /v1/check?uri=<url-encoded address>   ->   {}   or   {"threat":{"threatTypes":["SOCIAL_ENGINEERING"],"expireTime":"..."}}
```

## Run
```bash
kotlinc -d proxy.jar $(find src/main -name '*.kt')          # needs the Kotlin compiler (tested with 2.0.21)
export WEBRISK_API_KEY=...        # required; restrict it to the Web Risk API in Google Cloud
export PROXY_TOKEN=...            # optional shared secret; the app sends it as "Authorization: Bearer ..."
BIND=127.0.0.1 PORT=8080 java -cp proxy.jar:$(dirname $(which kotlinc))/../lib/kotlin-stdlib.jar com.patronhubdevs.qrshield.proxy.WebRiskProxyKt
```
Put it **behind an HTTPS reverse proxy** (TLS is not terminated here) and keep it bound to loopback.

## Security properties (each has a test in `src/test`)
- **SSRF:** the scanned address is only ever a query-parameter value sent to Google. The server never connects to it; the only outbound host is the fixed upstream, and upstream redirects are not followed.
- **No open relay:** only `GET /v1/check`; the address must be a plain http(s) URL, length-limited, without credentials or control characters.
- **Secrets:** the key comes from the environment, travels in a header, and is never written to a response or log. Optional bearer token compared in constant time.
- **Output hygiene:** only a strictly validated, re-serialised subset of Google's answer is returned; upstream errors become a generic 502.
- **Logging:** fixed event names only; no addresses, headers or tokens.

## Known limitations
- The rate limit is per client address as seen by this process. **Behind a reverse proxy every request appears to come from the proxy**, so the limit becomes global; also rate-limit at the proxy and require the token.
- Web Risk pricing, quotas and terms were not verified; monitor usage and set quotas in Google Cloud.
- Not hardened against slow-client attacks beyond the JDK server defaults.
