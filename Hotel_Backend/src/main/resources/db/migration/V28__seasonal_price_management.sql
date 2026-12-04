ALTER TABLE hotel.pricing_rules ADD COLUMN version integer NOT NULL DEFAULT 0 CHECK(version>=0);
ALTER TABLE hotel.pricing_rules ADD COLUMN replaces_rule_id bigint REFERENCES hotel.pricing_rules(id);
ALTER TABLE hotel.pricing_rules ADD COLUMN expired_at timestamptz;
ALTER TABLE hotel.pricing_rules ADD CONSTRAINT ck_pricing_expired_inactive CHECK(expired_at IS NULL OR NOT active);
ALTER TABLE hotel.pricing_rules ADD CONSTRAINT ck_pricing_not_self_replacement CHECK(replaces_rule_id IS NULL OR replaces_rule_id<>id);
