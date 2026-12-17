# Browser-only tester access

## Active hostname — 21 September 2026

**https://uat-hrmis.andapangasinan.com/** is active with a publicly trusted
Let's Encrypt certificate. Exact A/TXT values passed lookup through `1.1.1.1`,
`8.8.8.8` and both Wix nameservers. The existing DNS-01 order completed; normal
host DNS resolves to `192.168.1.5`. Windows public-trust HTTPS passed without a
custom CA, hosts override or certificate bypass. Login, status-only health,
cookie/security headers and anonymous protected-route redirects passed.
Only the proxy restarted; application/PostgreSQL process IDs were unchanged.
Second-PC browser check reported "site cannot be reached" (UAT-001); diagnosis
and successful retest are required. Port acceptance and human role UAT remain pending.

Certificate validity: `2026-09-21T06:18:58Z` through `2026-12-20T06:18:57Z`.
Manual DNS-01 renewal remains the user's responsibility: arrange renewal by
**20 November 2026** and escalate any failure before expiry. No renewal scheduler
or automatic Wix API integration has been installed.

Selected approach: **Option B, publicly trusted UAT hostname**. The user confirmed
there is no shared enterprise CA and that the DNS owner can authorize UAT records.
The host is in WORKGROUP; that alone would not establish trust on other PCs.
Option C (ICT centrally installing the existing root) is a fallback only if B is
unavailable. Neither approach asks normal testers to install certificates.

The old IP URL remains available with its internal CA for technical compatibility;
normal testers use the hostname. The user authorized and published the scoped
A/TXT records. Authoritative nameservers are `ns2.wixdns.net` and `ns3.wixdns.net`.
The assistant changed no DNS records. DNS/TLS setup is complete on the host;
browser-only acceptance on the second PC remains pending.

## Authorized DNS records — verified published

| Type | Wix host field | Fully qualified name | Value | TTL |
|---|---|---|---|---|
| A | `uat-hrmis` | `uat-hrmis.andapangasinan.com` | `192.168.1.5` | 1 hour |
| TXT | `_acme-challenge.uat-hrmis` | `_acme-challenge.uat-hrmis.andapangasinan.com` | `aQpox6pvO8PYxVhVO9CjAgCZzVNL8c98jimTyPf0bMg` | 1 hour |

The TXT name is exact; its value cannot be invented or reused from an example.
The UAT ACME order has now been created. Exact TXT value:

`aQpox6pvO8PYxVhVO9CjAgCZzVNL8c98jimTyPf0bMg`

Its authorization expires `2026-09-28T06:59:16Z`; do not reuse it for a replacement
or renewal order. Publication was explicitly confirmed by the user and validation passed.
Preserve any unrelated existing records/validation tokens. The owner must confirm each change.
Keep `www.andapangasinan.com`, `hrmis.andapangasinan.com`, apex, mail, nameservers
and unrelated records unchanged. No router forwarding or public inbound access.

DNS-01 proves domain control using a public TXT lookup and supports servers not
exposed to the Internet. See [Let's Encrypt challenge documentation](https://letsencrypt.org/docs/challenge-types/#dns-01-challenge).
For Wix DNS, see [TXT record administration](https://support.wix.com/en/article/adding-or-updating-txt-records-in-your-wix-account).
No Wix ACME API support is assumed. Public certificate issuance exposes the UAT
hostname in certificate transparency; the service itself remains LAN-restricted.

## ICT implementation and acceptance sequence

1. Obtain the scoped DNS authorization and identify certificate/renewal owner.
   Reserve the host address through the [DHCP request](UAT_DHCP_REQUEST.md).
2. Use an approved DNS-01 ACME client/operator workflow for exactly the UAT hostname;
   protect its account/certificate private keys outside source control. Obtain the
   live TXT value; owner authorizes/publishes it. Validate public propagation before
   challenge completion. Record issuance and expiry, without recording private keys.
3. Store the issued certificate chain/private key in protected installation paths.
   Permit Caddy's LocalService identity to read only what it needs. No CA/DNS account
   credentials belong in the application or a tester's browser.
4. Prepare and validate a Caddy configuration for the hostname with the issued
   chain/key, retaining the current LAN/loopback bindings and fixed forwarded
   headers. Back up the current protected configuration; activate with controlled
   service restart and verify readiness. Do not switch users before certificate
   chain, hostname and expiry checks pass. Roll back configuration if they fail.
5. Preserve the existing firewall: Public TCP 443, Caddy executable only, local
   `192.168.1.5`, remote `192.168.1.0/24`. Keep Java 8080 and PostgreSQL 5432 loopback.
   Router administrator confirms no relevant port-forwarding; no router setting
   was inspected or changed by this session.
6. Technical staff verifies DNS using the actual tester network/browser resolver.
   Private answers may be filtered by DNS-rebinding protection or browser secure-DNS
   policy. If so, ICT must arrange an approved central DNS solution; do not disable
   protections broadly or ask testers to edit hosts files.
7. Normal tester opens Edge/Chrome/Firefox, types the final URL, sees a warning-free
   login page and logs in. No terminal, trust import, software install or settings
   change. Record browser/version/time and result in [human UAT](HUMAN_UAT.md).
8. Technical staff separately verifies 443 reachable and 5432/8080 unreachable from
   that second PC. Record results; on-host loopback checks are not this test.

Until DNS automation is demonstrated, **renewal is manual**: a named ICT owner must
monitor actual certificate expiry, repeat DNS-01 with a new token, install the renewed
chain/key, restart/reload safely, and verify browser trust before expiry. Test renewal
during UAT and set an advance reminder/escalation. An initial issued certificate
does not prove renewal. The certificate is issued and installed. The user
explicitly accepted coordination of TXT records and ownership of manual renewal.

## Prepared local certificate tooling

Official Posh-ACME v4.34.0 was downloaded into ignored tools and installed under
`C:\HRMIS\runtime\Posh-ACME`. Its downloaded archive SHA-256 is
`BE7A7C53BD30C1044E6C053970C5A82BC2904CD6E12F61E2CE5E3CA681023795`
(locally recorded provenance, not an independent publisher signature). The account
is on Let's Encrypt's public-trust CA endpoint, for **the UAT hostname only**;
this is not issuance of the reserved production site's TLS certificate.

`Prepare-UatDnsCertificate.ps1` creates/reuses the scoped order and emits only
its public TXT challenge. Account/order keys remain in protected
`C:\HRMIS\config\acme`; no contact email was invented or registered. Do not rely
on CA email for renewal monitoring. On initial execution the module fell back to
the user's profile because the custom directory did not exist. The six newly
created files were checksum-verified into the protected installation, their fallback
copies removed, and the script corrected to create the directory before import.
Reopening the same order from the corrected location succeeded.

After explicit TXT publication approval, `Complete-UatDnsCertificate.ps1
-DnsPublicationApproved` checks the exact TXT on both authoritative nameservers
before acknowledging DNS-01. It does not change DNS or deploy the certificate.
Completion ran after explicit publication approval. `Stage-UatPublicTls.ps1`
installed the issued chain/key with LocalService read access, validated the candidate
Caddy configuration and retained the previous configuration. The administrator
restarted only `HRMIS-UAT-Proxy`; public-trust hostname checks then passed.
`C:\HRMIS\public\uat-certificate-status.json` records certificate paths, expiry,
hash and rollback configuration. Private/account keys remain outside the repository.
The staging script is initial-activation tooling, not an automatic renewal installer.

## Fallback C

Only if B is unavailable and ICT authorizes C, ICT centrally distributes the public
UAT root to approved managed devices and verifies each supported browser's trust.
Use the known public certificate fingerprint in [LOCAL_UAT_DEPLOYMENT.md](LOCAL_UAT_DEPLOYMENT.md).
Never distribute CA private keys. This is zero-action **for testers**, not
infrastructure-zero-configuration. The previous manual-import instructions are
ICT-only and must not be sent as normal tester prerequisites.
