# ICT request: reserve the local UAT address

Status: **Prepared; not submitted or applied.** Router changes need the responsible
ICT administrator's authorization. No router settings were changed.

| Request field | Value |
|---|---|
| Purpose | Fictional LGU LAN HRMIS UAT |
| Adapter | Host Wi-Fi, currently Up |
| Observed adapter MAC | `E0-0A-F6-48-6D-C5` |
| Requested reservation | `192.168.1.5` on `192.168.1.0/24` |
| Current assignment | DHCP |
| Proposed browser URL | `https://uat-hrmis.andapangasinan.com/` (pending DNS/TLS) |
| Exposure | Approved LAN subnet to Caddy TCP 443 only |

ICT must confirm the active DHCP lease/client identifier, any Wi-Fi MAC
randomization setting, address availability and absence of conflicts before
reserving this address. Reserve against the actual stable client identity; do not
blindly copy an observed MAC if the lease uses another identifier. Preserve gateway,
subnet, DNS and other clients' leases. Do not add port forwarding.

If `192.168.1.5` cannot be reserved, return an approved alternative before changing
anything; proxy bindings, firewall scope and DNS must be updated together. Until
reservation is confirmed, check the address before UAT sessions and stop announcing
the old URL if it changes.

- ICT owner / ticket: pending
- Approved address and client identifier: pending
- Applied date/time: pending
- Lease renewal and browser verification: pending
