# Home LAN functional UAT

Use **https://192.168.100.188/** on the trusted home LAN. Public DNS/TLS is
deferred until office access is available; it does not block home functional UAT.
Do not use the public hostname for this temporary home setup. No hosts-file edit,
plaintext HTTP, public DNS change or Oracle deployment is needed.

The three automatic services run on the host. Caddy TCP443 is allowed only from
`192.168.100.0/24`; PostgreSQL5432 and Java8080 remain loopback-only. The address
is not a confirmed DHCP reservation: recheck it before a session. Router changes
remain separate; no isolation setting or forwarding has been changed.

## One-time trust on each personally approved test device

Copy only `C:\HRMIS\public\HRMIS-HOME-UAT-root.cer` from the host to the device,
using USB or another trusted file-transfer method. This is a public DER certificate,
not a private key. Never transfer the Caddy data directory or any `.key` file.

- Subject: `CN=Caddy Local Authority - 2026 ECC Root`
- SHA-256 of exported file:
  `9E990AEAF6F3002329019B229DAB2171228AA597D084268F680B661226C919E4`
- Certificate thumbprint:
  `A8B3A1EADC02AEFADAE8D6CF7BEB94D9DCE510DB`

Trust applies to certificates issued by this local CA. Install it only on your
approved test devices and remove this specific trust entry when home UAT ends.
Do not bypass browser certificate warnings.

### Windows — Edge or Chrome

After saving the file in Downloads, run in a normal PowerShell window for the
Windows account that will use the browser (no machine-wide trust required):

```powershell
$certPath = Join-Path $env:USERPROFILE 'Downloads\HRMIS-HOME-UAT-root.cer'
if ((Get-FileHash -LiteralPath $certPath -Algorithm SHA256).Hash -ne
    '9E990AEAF6F3002329019B229DAB2171228AA597D084268F680B661226C919E4') {
    throw 'Wrong certificate: do not import.'
}
Import-Certificate -FilePath $certPath -CertStoreLocation Cert:\CurrentUser\Root
```

On the host itself, substitute
`$certPath = 'C:\HRMIS\public\HRMIS-HOME-UAT-root.cer'`.
Accept the Windows confirmation only for the matching certificate. Close/reopen
the browser, then visit the HTTPS IP URL. A GUI alternative is to double-click the
verified file, choose Install Certificate / Current User / Place all certificates
in the following store / Trusted Root Certification Authorities / Finish.

At the end of home UAT, remove only this certificate:

```powershell
Remove-Item 'Cert:\CurrentUser\Root\A8B3A1EADC02AEFADAE8D6CF7BEB94D9DCE510DB'
```

### iPhone / iPad

Transfer and open the `.cer` on your device; install its downloaded certificate
profile through Settings / General / VPN & Device Management. Then enable this
root under Settings / General / About / Certificate Trust Settings. Apple requires
this separate full-trust step for manually installed roots:
[Apple instructions](https://support.apple.com/en-ie/102390).
Open Safari at the HTTPS IP URL. Remove this particular installed profile when done.

### Android phone/tablet — selected test device

1. Copy `HRMIS-HOME-UAT-root.cer` to the phone's Downloads folder using USB from
   the host; verify the source file hash above before transfer.
2. Open Settings / Security & privacy / More security settings / Encryption &
   credentials / Install a certificate / **CA certificate**. Menu labels vary by
   manufacturer/version; searching Settings for "CA certificate" can locate it.
   Do not choose Wi-Fi certificate or VPN/app client certificate.
3. Confirm the CA-install prompt, unlock with your device PIN, and choose the
   transferred `.cer`. Install only this personally approved home UAT root.
4. Connect to the trusted home Wi-Fi, reopen Chrome, and visit
   **https://192.168.100.188/**. Require a warning-free login page.

If a managed device disallows user CAs or no CA option exists, report the device
model/Android version; do not disable browser checks. Android browser acceptance
is pending an actual device result. Remove this specific Caddy root through the
user trusted-credentials list when finished; do not clear all credentials.

## Credentials and fictional testing

The host operator can retrieve the bootstrap administrator credentials locally from
protected `C:\HRMIS\config\uat-accounts.json`. Fictional Employee, Head, Mayor and
HR account credentials created by the successful smoke are in protected
`C:\HRMIS\config\uat-smoke.properties`. Share only the assigned test account through
a private channel; do not attach these files to Git, screenshots or bug reports.

Use separate browser profiles for each role, create new fictional applications,
and preserve the finalized smoke fixture. No real employee records, medical files
or real signatures. Follow HUMAN_UAT.md for role coverage, substituting this home
URL. The automated workflow passed; human acceptance is still to be recorded.

## Second-device acceptance

Connect to the trusted home LAN, complete the one-time CA trust step, and open
**https://192.168.100.188/**. Require no certificate warning and a loaded login
page, then log in. Record device/browser, time and result. If unreachable, test
Wi-Fi-to-wired reachability and inspect router isolation; do not bypass TLS or
change router settings without approval.

Separately, on an approved Windows test client:

```powershell
Test-NetConnection 192.168.100.188 -Port 443
Test-NetConnection 192.168.100.188 -Port 5432
Test-NetConnection 192.168.100.188 -Port 8080
```

Require 443 success and 5432/8080 failure. Host-local results do not establish
second-device acceptance. LGU UAT-001 remains a separate, unresolved network issue.

## Later office work

Public A/TXT publication and the public certificate are deferred. Recheck the
intended serving host/IP when office DNS access returns. The pending home ACME
authorization expires 28 September 2026; refresh the order/challenge if required.
Do not blindly publish an expired TXT or an address for the wrong LAN.
