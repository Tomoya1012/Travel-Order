\set ON_ERROR_STOP on
SET search_path=hrmis;
SET TIME ZONE 'UTC';
-- No personal fields or file bytes are selected. Run while writes are stopped.
SELECT 'flyway',version,success FROM flyway_schema_history ORDER BY installed_rank;
SELECT 'counts', 'accounts',count(*) FROM leave_accounts
UNION ALL SELECT 'counts','ledger',count(*) FROM leave_transactions
UNION ALL SELECT 'counts','applications',count(*) FROM leave_applications
UNION ALL SELECT 'counts','events',count(*) FROM leave_application_events
UNION ALL SELECT 'counts','audit',count(*) FROM audit_logs
UNION ALL SELECT 'counts','supporting',count(*) FROM leave_supporting_documents
UNION ALL SELECT 'counts','reviews',count(*) FROM leave_supporting_reviews
UNION ALL SELECT 'counts','form6',count(*) FROM leave_form6_documents;
SELECT 'ledger_totals',transaction_type,count(*),sum(amount) FROM leave_transactions GROUP BY transaction_type ORDER BY transaction_type;
DO $$ BEGIN
 IF EXISTS(SELECT 1 FROM flyway_schema_history WHERE NOT success)
 OR NOT EXISTS(SELECT 1 FROM flyway_schema_history WHERE version='20' AND success)
 THEN RAISE EXCEPTION 'Migration history check failed'; END IF;
 IF EXISTS(SELECT 1 FROM leave_accounts a WHERE NOT EXISTS(SELECT 1 FROM leave_transactions t
 WHERE t.leave_account_id=a.id AND t.transaction_type='OPENING_BALANCE'))
 THEN RAISE EXCEPTION 'Opening ledger reconciliation failed'; END IF;
 IF EXISTS(SELECT 1 FROM leave_applications a WHERE a.status='FINALIZED' AND
 (SELECT count(*) FROM leave_hr_certifications h WHERE h.application_id=a.id)<>1)
 THEN RAISE EXCEPTION 'Finalization evidence check failed'; END IF;
 IF EXISTS(SELECT 1 FROM leave_hr_certifications h WHERE
 (h.certified_charge>0 AND NOT EXISTS(SELECT 1 FROM leave_transactions t
 WHERE t.id=h.transaction_id AND t.amount=h.certified_charge AND t.transaction_type='DEDUCTION'
 AND t.source='HR_FINALIZATION' AND t.reference=h.application_id::text)) OR
 (h.certified_charge=0 AND (h.transaction_id IS NOT NULL OR h.days_with_pay IS DISTINCT FROM 0
 OR h.days_without_pay IS NULL OR h.days_without_pay<=0 OR h.balance_before<>h.balance_after
 OR EXISTS(SELECT 1 FROM leave_transactions t WHERE t.source='HR_FINALIZATION' AND t.reference=h.application_id::text))))
 THEN RAISE EXCEPTION 'Certification deduction check failed'; END IF;
 IF EXISTS(SELECT 1 FROM leave_supporting_documents WHERE sha256<>encode(sha256(content),'hex') OR byte_size<>octet_length(content))
 OR EXISTS(SELECT 1 FROM leave_form6_documents WHERE content_sha256<>encode(sha256(content),'hex'))
 THEN RAISE EXCEPTION 'Stored file hash check failed'; END IF;
 IF EXISTS(SELECT 1 FROM leave_applicant_signatures WHERE sha256<>encode(sha256(png),'hex'))
 OR EXISTS(SELECT 1 FROM leave_head_actions WHERE sha256<>encode(sha256(png),'hex'))
 OR EXISTS(SELECT 1 FROM leave_authority_decisions WHERE sha256<>encode(sha256(png),'hex'))
 OR EXISTS(SELECT 1 FROM leave_hr_certifications WHERE sha256<>encode(sha256(png),'hex'))
 THEN RAISE EXCEPTION 'Signature hash check failed'; END IF;
END $$;
-- Exact per-table content fingerprints include all evidence/signatures/audit/ledger without
-- emitting data. External before/after comparison also detects omissions and byte changes.
SELECT format('SELECT %L AS table_name,count(*) AS rows,md5(coalesce(string_agg(row_hash,'''' ORDER BY row_hash),'''')) AS fingerprint FROM (SELECT md5(to_jsonb(t)::text) row_hash FROM %I.%I t) hashes;',
 table_name,table_schema,table_name)
FROM information_schema.tables WHERE table_schema='hrmis' AND table_type='BASE TABLE'
ORDER BY table_name \gexec
