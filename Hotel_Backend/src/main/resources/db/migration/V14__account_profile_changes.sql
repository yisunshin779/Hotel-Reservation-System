-- UC04: profile fields and a verified email-change request. Existing identity links remain unchanged.
ALTER TABLE hotel.account ADD COLUMN dia_chi text;
ALTER TABLE hotel.account ADD COLUMN quoc_tich varchar(80);
ALTER TABLE hotel.customers ADD COLUMN address text;
ALTER TABLE hotel.verification_token ADD COLUMN pending_email varchar(100);
ALTER TABLE hotel.account_email_outbox DROP CONSTRAINT account_email_outbox_purpose_check;
ALTER TABLE hotel.account_email_outbox ADD CONSTRAINT account_email_outbox_purpose_check
 CHECK (purpose IN ('VERIFY_EMAIL','RESET_PASSWORD','PASSWORD_CHANGED','EMAIL_CHANGE'));
