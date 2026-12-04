-- OC-26.01: "tên không trùng trong nhóm" uses the canonical service_group added by V35 (D-2026-12-02-04).
-- The V24 index keys on the free-text category, so a legacy service labelled 'Giặt ủi' and a new one
-- created as 'LAUNDRY' could share a name although both are in the LAUNDRY group. This unique index makes
-- PostgreSQL reject the second row, including when two requests insert concurrently.
-- The V24 index is kept. No row is renamed, merged or deleted: ids, service_usages and invoices are left
-- untouched. Soft-deleted rows (deleted_at) are no longer offered by the catalogue and are not compared.
--
-- Existing duplicates need a business decision, so the migration does not choose. It stops and lists every
-- conflict (ids, category, active, usage count) for reconciliation; re-run Flyway once they are resolved.
-- Reconcile by renaming as many services as needed to leave at most one row per normalized name, e.g.
--   UPDATE hotel.services SET name='<approved name>',version=version+1 WHERE id=<id>;
-- The id, its service_usages and the invoices that reference them stay unchanged.
-- Stopping a service (active=false) does NOT resolve a conflict: inactive services keep their name in the catalogue
-- and are still compared. Only a duplicate with usages=0 may instead be removed through the catalogue delete
-- (OC-26.04), which refuses services that were used. Do not merge services or move usages between ids.
-- The README has the read-only check for databases at V38, before this function exists.
-- Under Flyway the SHARE lock taken in the block lasts until the index exists; if the script is run in
-- autocommit mode, a duplicate inserted in between still makes CREATE UNIQUE INDEX fail.
-- PostgreSQL lower() under the C locale leaves accented Vietnamese capitals unchanged.
-- Fold ASCII and Vietnamese capitals explicitly, then preserve lower() for other characters.
CREATE FUNCTION hotel.normalize_service_name(service_name text) RETURNS text
LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS $$
 SELECT lower(translate(btrim(service_name),
   'ABCDEFGHIJKLMNOPQRSTUVWXYZĐÀÁẢÃẠĂẰẮẲẴẶÂẦẤẨẪẬÈÉẺẼẸÊỀẾỂỄỆÌÍỈĨỊÒÓỎÕỌÔỒỐỔỖỘƠỜỚỞỠỢÙÚỦŨỤƯỪỨỬỮỰỲÝỶỸỴ',
   'abcdefghijklmnopqrstuvwxyzđàáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵ'))
$$;

DO $$
DECLARE conflicts text;
BEGIN
 LOCK TABLE hotel.services IN SHARE MODE;
 SELECT string_agg(format('branch_id=%s service_group=%s name=%L service_ids=[%s]',
                          branch_id,service_group,display_name,members),'; ' ORDER BY branch_id,service_group,normalized)
 INTO conflicts
 FROM (
   SELECT s.branch_id,s.service_group,hotel.normalize_service_name(s.name) AS normalized,min(btrim(s.name)) AS display_name,
          string_agg(format('%s category=%L active=%s usages=%s',s.id,s.category,s.active,
                     (SELECT count(*) FROM hotel.service_usages u WHERE u.service_id=s.id)),', ' ORDER BY s.id) AS members
   FROM hotel.services s
   WHERE s.deleted_at IS NULL
   GROUP BY s.branch_id,s.service_group,hotel.normalize_service_name(s.name)
   HAVING count(*)>1
 ) duplicate;
 IF conflicts IS NOT NULL THEN
   RAISE EXCEPTION 'V39 cannot add uq_services_group_name: services share a name within a branch and service_group: %', conflicts
     USING ERRCODE='23505',
           HINT='Rename enough services in each conflict to business-approved names (ids, service_usages and invoices stay unchanged). Re-run the README check until it returns no conflicts, then re-run Flyway. Setting active=false does not resolve a conflict: inactive services are still compared. Only a duplicate with usages=0 may be deleted instead (OC-26.04).';
 END IF;
END $$;

CREATE UNIQUE INDEX uq_services_group_name
 ON hotel.services(branch_id,service_group,hotel.normalize_service_name(name))
 WHERE deleted_at IS NULL;
