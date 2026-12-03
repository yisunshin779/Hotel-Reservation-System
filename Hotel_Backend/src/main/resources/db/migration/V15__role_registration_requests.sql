CREATE TABLE hotel.role_registration_requests (
    account_id uuid PRIMARY KEY REFERENCES hotel.account(id),
    requested_role varchar(20) NOT NULL CHECK (requested_role IN ('RECEPTIONIST','MANAGER','HOUSEKEEPING','ADMIN')),
    branch_id bigint REFERENCES hotel.branches(id),
    reason varchar(500) NOT NULL,
    status varchar(12) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED')),
    reviewed_by uuid REFERENCES hotel.account(id),
    review_note varchar(500),
    created_at timestamptz NOT NULL DEFAULT now(),
    reviewed_at timestamptz,
    CHECK ((requested_role = 'ADMIN' AND branch_id IS NULL) OR (requested_role <> 'ADMIN' AND branch_id IS NOT NULL))
);
CREATE INDEX role_registration_pending_idx ON hotel.role_registration_requests(status, created_at);
