HRMIS DEMO CLIENT CERTIFICATE

The server generates its own local certificate authority. No private key ships
with this package. The server and clients must stay on the trusted office LAN.

In Server Manager choose Client Certificate Setup and export the PUBLIC .cer.
Your IT administrator verifies and installs this public root on approved clients.
Never transfer files ending in .key or the server's data/config directories.
Do not bypass certificate warnings or use HTTP.

Windows: open the verified .cer, Install Certificate, Current User,
Trusted Root Certification Authorities. Reopen Edge/Chrome.
Android: Settings, Security, certificate installation, CA certificate.
iPhone/iPad: install the certificate profile, then enable its trust in
Settings, General, About, Certificate Trust Settings.
Device menus and organization policies may differ; ask IT if installation is blocked.

Open the HTTPS URL displayed by the manager. Remove this specific root trust
when the demonstration is finished. Do not remove unrelated certificates.
