# Production security contract

See [deployment](PRODUCTION_DEPLOYMENT.md) for the external variable table.
The release identity owns only the dedicated schema/objects. Runtime has explicit
SELECT/INSERT and only needed UPDATE/DELETE privileges, sequence usage and function
execution. It has no object/database ownership, role membership, CREATE, TEMP,
TRIGGER, TRUNCATE, replication or superuser powers. Existing invoker triggers still
enforce immutable ledger/workflow/documents. Flyway history is runtime SELECT only.
Default grants do not automatically authorize future objects. Administrative DB/OS
access remains privileged and outside the runtime boundary.

Production startup checks role flags, schema/database CREATE/TEMP, object-owner
membership, disabled triggers and V19 history. This is defense in depth, not a
claim that database credentials replace application authorization. Anyone holding
runtime credentials can perform its DML subject to database constraints; protect
them accordingly. Provision and verify using `ops/database/*.sql`.

## Proxy/TLS

No host is selected. `ops/proxy/nginx.conf.example` is optional and cannot be used
until all REPLACE values are supplied and `nginx -t` succeeds. Port 80 redirects
to the fixed canonical HTTPS host. Java binds only loopback. Host firewall must
block public access to Java and PostgreSQL; do not run an untrusted local proxy.

Tomcat native forwarded-header handling trusts loopback proxies only. The proxy
must overwrite X-Forwarded-For with the socket client address (never append public
input), set canonical Host/forwarded host/proto/port and remove Forwarded/X-Real-IP.
The application's login throttle then sees the verified client address through
`getRemoteAddr()`. Audit events continue using persisted account identities; no
new client-IP audit field is invented. Test spoofed headers from outside the host.

Secure/HttpOnly/SameSite=Lax session cookies and existing CSP/frame/cache protections
remain. HTTPS enables Spring Security HSTS; the proxy template also covers proxy
errors. Validate before enabling a one-year HSTS policy; do not add preload or
includeSubDomains without domain-owner approval. HSTS is not a certificate fix.
Assign certificate issuance/renewal to the chosen ACME/hosting mechanism, protect
private keys for the proxy service only, test automated renewal/reload and monitor
expiry. No domain, certificate or renewal scheduler is fabricated here.

## Secret ownership and rotation

- Runtime account/service can read only runtime DB credentials.
- Release operator/process can read migration credentials; remove them from the
  runtime service and ordinary interactive environment.
- Bootstrap credentials exist only for initial non-web setup. Emergency material,
  digest, UUID/version and temporary password live in separately protected storage;
  revoke/rotate after use and remove maintenance environment values.
- PostgreSQL CLI scripts require PGPASSFILE (Unix mode 0600; Windows ACL limited to
  operator/service). No passwords in arguments, scripts, process logs or manifests.
- Protect backup encryption keys separately from backups. TLS keys belong to the
  proxy service/secret store. Rotate credentials via the DB/secret system, restart
  affected pools/services and verify old credentials fail. Coordinate release and
  restore access; do not weaken runtime permissions during rotation.

## Logging/privacy

Production profiles disable debug/trace, use INFO Spring/root and WARN Hibernate,
disable PDFBox diagnostics and suppress binary response logging.
JDBC server error details are disabled on application datasource connections to
avoid propagating private row values through exception details. Do not enable
SQL bind, HTTP body, request-detail or parser logging in production. The effective
configuration guard rejects unsafe primary settings; external per-class debug
overrides must also be prohibited in managed configuration. Logs contain operational
errors, never intended request/file bodies. PostgreSQL and proxy log configuration
must separately avoid bind values/private query strings. Proxy access logging is
off in the example; choose sanitized operational metrics with privacy approval.

Host services should capture stdout/stderr into protected, rotated storage with
explicit size and age limits, capacity alerts and controlled export. Log retention,
medical-data access and backup retention need HR/privacy approval. Do not equate
this preparation with legal compliance, malware scanning or production acceptance.

References: [Spring Boot proxy handling](https://docs.spring.io/spring-boot/how-to/webserver.html),
[PostgreSQL schema privileges](https://www.postgresql.org/docs/17/ddl-schemas.html).
