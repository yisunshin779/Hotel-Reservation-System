package com.Hotel.config;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.sql.DataSource;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * #7: start-up refuses feature flags whose schema objects are missing, by reading the catalog.
 * V12 cases: Payment and the delivery outboxes need V12 even when V11 and V13 are present and Flyway is off.
 * 24/11: the schema mode comes from configuration (hotel.schema.mode); an operational database must have every
 * table Payment and Checkout use, a report-only one (report-demo profile) may lack them.
 */
class SchemaCompatibilityCheckTest {
    private static EmbeddedPostgres pg;

    @BeforeAll
    static void start() throws Exception {
        pg = EmbeddedPostgres.builder().setPort(0).start();
        var admin = new JdbcTemplate(pg.getPostgresDatabase());
        for (String db : List.of("full_schema", "v10_schema", "v13_without_v11", "v13_without_v12", "v12_reverted",
                "report_only")) {
            admin.execute("CREATE DATABASE " + db);
        }
        Flyway.configure().dataSource(source("full_schema")).schemas("hotel").load().migrate();
        admin.execute("CREATE DATABASE inventory_without_inactive_filter TEMPLATE full_schema");
        String oldInventory=Files.readString(Path.of("src/main/resources/db/migration/V8__hotel_operations_baseline.sql"));
        int inventoryStart=oldInventory.lastIndexOf("CREATE OR REPLACE FUNCTION available_count(");
        int inventoryEnd=oldInventory.indexOf("$$;",inventoryStart)+3;
        new JdbcTemplate(source("inventory_without_inactive_filter")).execute("SET search_path TO hotel; "+oldInventory.substring(inventoryStart,inventoryEnd));
        // OC-07.03 / OC-20.02 / OC-26.01: each of V37, V38 and V39 missing alone.
        admin.execute("CREATE DATABASE no_hold_expiry_notice TEMPLATE full_schema");
        String v12=Files.readString(Path.of("src/main/resources/db/migration/V8__hotel_operations_baseline.sql"));
        int expiryStart=v12.indexOf("CREATE OR REPLACE FUNCTION expire_holds()");
        int expiryEnd=v12.indexOf("END $$;",expiryStart)+"END $$;".length();
        new JdbcTemplate(source("no_hold_expiry_notice")).execute("SET search_path TO hotel; "+v12.substring(expiryStart,expiryEnd));
        admin.execute("CREATE DATABASE no_no_show_policy TEMPLATE full_schema");
        new JdbcTemplate(source("no_no_show_policy")).execute("ALTER TABLE hotel.reservation_details DISABLE TRIGGER snapshot_no_show_policy");
        admin.execute("CREATE DATABASE no_service_group_unique TEMPLATE full_schema");
        new JdbcTemplate(source("no_service_group_unique")).execute("DROP INDEX hotel.uq_services_group_name");
        admin.execute("CREATE DATABASE mandatory_walkin_email TEMPLATE full_schema");
        new JdbcTemplate(source("mandatory_walkin_email")).execute("ALTER TABLE hotel.reservation_guest_contacts ALTER COLUMN email SET NOT NULL");
        admin.execute("CREATE DATABASE no_policy_snapshot TEMPLATE full_schema");
        admin.execute("CREATE DATABASE no_cancellation TEMPLATE full_schema");
        admin.execute("CREATE DATABASE no_cancellation_guards TEMPLATE full_schema");
        admin.execute("CREATE DATABASE no_change_snapshots TEMPLATE full_schema");
        admin.execute("CREATE DATABASE no_branch_management TEMPLATE full_schema");
        admin.execute("CREATE DATABASE no_service_catalogue TEMPLATE full_schema");
        admin.execute("CREATE DATABASE no_audit_guards TEMPLATE full_schema");
        admin.execute("CREATE DATABASE no_security_audit_context TEMPLATE full_schema");
        admin.execute("CREATE DATABASE no_promotion_management TEMPLATE full_schema");
        admin.execute("CREATE DATABASE no_seasonal_price_management TEMPLATE full_schema");
        admin.execute("CREATE DATABASE no_maintenance_management TEMPLATE full_schema");
        admin.execute("CREATE DATABASE no_room_issues TEMPLATE full_schema");
        admin.execute("CREATE DATABASE no_review_criteria TEMPLATE full_schema");
        admin.execute("CREATE DATABASE mandatory_cancel_reason TEMPLATE full_schema");
        new JdbcTemplate(source("mandatory_cancel_reason")).execute("ALTER TABLE hotel.reservation_cancellations ADD CONSTRAINT reservation_cancellations_reason_check CHECK(length(btrim(reason))>0)");
        new JdbcTemplate(source("no_cancellation")).execute("DROP TABLE hotel.reservation_notice_requests; DROP TABLE hotel.reservation_cancellations");
        operational("v10_schema");
        // V12 does not depend on hotel.account; applying it here isolates the missing V13.
        migration("v10_schema", "V9__legacy_jpa_tables.sql", "V10__google_subject.sql", "V12__payment_expiry_and_outbox.sql");
        operational("v13_without_v11");
        migration("v13_without_v11", "V9__legacy_jpa_tables.sql", "V10__google_subject.sql",
                "V12__payment_expiry_and_outbox.sql", "V13__account_sessions_audit_outbox.sql", "V14__account_profile_changes.sql", "V15__room_description.sql", "V16__cancellation_policy_snapshot.sql", "V17__reservation_cancellation.sql");
        // Every V11 and V13 marker is present, V12 was skipped (no Flyway history is consulted).
        operational("v13_without_v12");
        migration("v13_without_v12", "V9__legacy_jpa_tables.sql", "V10__google_subject.sql",
                "V11__booking_identity_bridge.sql", "V13__account_sessions_audit_outbox.sql", "V14__account_profile_changes.sql", "V15__room_description.sql", "V16__cancellation_policy_snapshot.sql", "V17__reservation_cancellation.sql", "V18__reservation_changes.sql", "V19__optional_cancellation_reason.sql", "V20__booking_confirmation.sql", "V21__late_arrival_deadline.sql", "V22__no_show_processing.sql", "V23__branch_management.sql", "V24__service_catalogue_management.sql", "V25__append_only_audit.sql", "V26__security_audit_context.sql", "V27__promotion_management.sql", "V28__seasonal_price_management.sql", "V29__room_maintenance_management.sql", "V30__housekeeping_room_issues.sql", "V31__review_criteria.sql", "V32__walk_in_optional_contact_email.sql", "V33__inactive_room_inventory.sql", "V34__room_catalogue_version.sql", "V35__open_oc_business_rules.sql", "V36__cancellation_policy_defaults.sql", "V37__hold_expiry_notice.sql", "V38__room_type_no_show_policy.sql", "V39__service_name_unique_per_group.sql", "V40__amenity_booking_history.sql", "V41__role_registration_requests.sql");
        // Fully migrated, then an operator re-runs the pre-V12 cancel_reservation body from 02_operations.sql.
        Flyway.configure().dataSource(source("v12_reverted")).schemas("hotel").load().migrate();
        String operations = Files.readString(Path.of("../Hotel_Database/sql/02_operations.sql"));
        int start = operations.indexOf("CREATE OR REPLACE FUNCTION cancel_reservation");
        int end = operations.indexOf("END $$;", start) + "END $$;".length();
        new JdbcTemplate(source("v12_reverted")).execute("SET search_path TO hotel; " + operations.substring(start, end));
        new JdbcTemplate(source("report_only")).execute(Files.readString(Path.of("../Hotel_Database/sql/01_schema.sql")));
        // Fully migrated, then one table Payment or Checkout uses is missing altogether.
        for (String table : OPERATIONAL_TABLES) {
            admin.execute("CREATE DATABASE missing_" + table + " TEMPLATE full_schema");
            new JdbcTemplate(source("missing_" + table)).execute("DROP TABLE hotel." + table + " CASCADE");
        }
    }

    /** The tables named in the finding; each one alone must stop an operational start-up. */
    @Test void canonicalRoomIssuesRequireBothTableAndEnabledHistoryGuard(){
        var jdbc=new JdbcTemplate(source("no_room_issues"));
        jdbc.execute("ALTER TABLE hotel.room_issues DISABLE TRIGGER guard_room_issue_history");
        checkOn("no_room_issues").withPropertyValues("hotel.booking.canonical-enabled=true").run(context->{
            assertNotNull(context.getStartupFailure());assertTrue(rootMessage(context.getStartupFailure()).contains("V30"));
        });
        jdbc.execute("DROP TABLE hotel.room_issues");
        checkOn("no_room_issues").withPropertyValues("hotel.booking.canonical-enabled=true").run(context->{
            assertNotNull(context.getStartupFailure());assertTrue(rootMessage(context.getStartupFailure()).contains("V30"));
        });
    }

    @Test void canonicalReviewCriteriaRequireColumnsAndConstraints(){
        var jdbc=new JdbcTemplate(source("no_review_criteria"));
        jdbc.execute("ALTER TABLE hotel.reviews DROP CONSTRAINT ck_reviews_location_score");
        checkOn("no_review_criteria").withPropertyValues("hotel.booking.canonical-enabled=true").run(context->{
            assertNotNull(context.getStartupFailure());assertTrue(rootMessage(context.getStartupFailure()).contains("V31"));
        });
        jdbc.execute("ALTER TABLE hotel.reviews ADD CONSTRAINT ck_reviews_location_score CHECK(location_score BETWEEN 1 AND 5)");
        jdbc.execute("ALTER TABLE hotel.reviews DROP COLUMN amenities_score");
        checkOn("no_review_criteria").withPropertyValues("hotel.booking.canonical-enabled=true").run(context->{
            assertNotNull(context.getStartupFailure());assertTrue(rootMessage(context.getStartupFailure()).contains("V31"));
        });
    }

    private static final List<String> OPERATIONAL_TABLES =
            List.copyOf(SchemaCompatibilityCheck.OPERATIONAL_TABLES.keySet());

    private static ApplicationContextRunner checkOn(String db) {
        // These catalog checks are sequential. Reuse one connection per context instead of opening
        // a new PostgreSQL connection for every table/column; destroy it with the context.
        var dataSource = new org.springframework.jdbc.datasource.SingleConnectionDataSource(
                pg.getJdbcUrl("postgres", db), "postgres", "", true);
        return new ApplicationContextRunner()
                .withBean(DataSource.class, () -> dataSource)
                .withBean(JdbcTemplate.class, () -> new JdbcTemplate(dataSource))
                .withBean(SchemaCapabilities.class)
                .withBean(SchemaCompatibilityCheck.class)
                .withPropertyValues("spring.flyway.enabled=false");
    }

    private static String rootMessage(Throwable failure) {
        StringBuilder text = new StringBuilder();
        for (Throwable t = failure; t != null; t = t.getCause()) {
            text.append(t.getMessage()).append('\n');
        }
        return text.toString();
    }

    @Test
    void operationalStartupFailsWhenAPaymentOrCheckoutTableIsMissing() {
        for (String table : OPERATIONAL_TABLES) {
            for (String mode : List.of("hotel.booking.canonical-enabled=false", "hotel.booking.canonical-enabled=true")) {
                checkOn("missing_" + table).withPropertyValues(mode).run(context -> {
                    assertNotNull(context.getStartupFailure(), table + " " + mode);
                    String message = rootMessage(context.getStartupFailure());
                    assertTrue(message.contains("hotel." + table + " is missing"), message);
                    assertTrue(message.contains(SchemaCompatibilityCheck.OPERATIONAL_TABLES.get(table)),
                            message);
                });
            }
        }
        // A report-only database (01_schema.sql) is not an operational database.
        checkOn("report_only").run(context -> {
            assertNotNull(context.getStartupFailure());
            String message = rootMessage(context.getStartupFailure());
            for (String table : OPERATIONAL_TABLES) {
                if (!"01_schema.sql".equals(SchemaCompatibilityCheck.OPERATIONAL_TABLES.get(table))) {
                    assertTrue(message.contains("hotel." + table + " is missing"), message);
                }
            }
        });
    }

    @Test
    void reportOnlyModeIsExplicitAndStillChecksWhatIsPresent() {
        checkOn("report_only").withPropertyValues("hotel.schema.mode=report-only")
                .run(context -> assertNull(context.getStartupFailure()));
        // Report-only does not hide a half-applied Payment schema, and does not combine with canonical booking.
        checkOn("v13_without_v12").withPropertyValues("hotel.schema.mode=report-only").run(context -> {
            assertNotNull(context.getStartupFailure());
            assertTrue(rootMessage(context.getStartupFailure()).contains("V12__payment_expiry_and_outbox.sql"));
        });
        checkOn("full_schema").withPropertyValues("hotel.schema.mode=report-only", "hotel.booking.canonical-enabled=true")
                .run(context -> {
                    assertNotNull(context.getStartupFailure());
                    assertTrue(rootMessage(context.getStartupFailure()).contains("hotel.schema.mode=report-only"));
                });
        checkOn("full_schema").withPropertyValues("hotel.schema.mode=reports")
                .run(context -> assertNotNull(context.getStartupFailure()));
        checkOn("full_schema").run(context -> assertNull(context.getStartupFailure()));
    }

    /** The whole backend, with Flyway off (database migrated by CLI), refuses to start without the table. */
    @Test
    void applicationStartupFailsOnAnOperationalDatabaseWithoutTheOutboxTable() {
        String db = "missing_booking_confirmation_requests";
        var failure = assertThrows(Throwable.class, () -> {
            // Command-line arguments: they override application.yaml, as HOTEL_* variables do in a deployment.
            try (var context = new org.springframework.boot.builder.SpringApplicationBuilder(com.Hotel.HotelSystem.class)
                    .run("--spring.datasource.url=" + pg.getJdbcUrl("postgres", db),
                            "--spring.datasource.username=postgres", "--spring.datasource.password=",
                            "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=none", "--server.port=0",
                            "--hotel.notifications.dispatch-enabled=false", "--hotel.payment.expiry-enabled=false",
                            "--management.health.mail.enabled=false", "--logging.level.root=WARN")) {
                assertNotNull(context); // started: the check did not run
            }
        });
        String message = rootMessage(failure);
        assertTrue(message.contains("hotel.booking_confirmation_requests is missing") && message.contains("07_payment.sql"),
                message);
        // Only the schema check stopped it: the same start-up succeeds on the complete database.
        try (var context = new org.springframework.boot.builder.SpringApplicationBuilder(com.Hotel.HotelSystem.class)
                .run("--spring.datasource.url=" + pg.getJdbcUrl("postgres", "full_schema"),
                        "--spring.datasource.username=postgres", "--spring.datasource.password=",
                        "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=none", "--server.port=0",
                        "--hotel.notifications.dispatch-enabled=false", "--hotel.payment.expiry-enabled=false",
                        "--management.health.mail.enabled=false", "--logging.level.root=WARN")) {
            assertTrue(context.isRunning());
        }
    }

    @AfterAll
    static void stop() throws Exception {
        pg.close();
    }

    private static DataSource source(String db) {
        return new DriverManagerDataSource(pg.getJdbcUrl("postgres", db), "postgres", "");
    }

    private static void operational(String db) throws Exception {
        var jdbc = new JdbcTemplate(source(db));
        for (String file : List.of("01_schema.sql", "02_operations.sql", "05_checkin_checkout.sql",
                "06_stay_contracts.sql", "07_payment.sql", "08_invoice_adjustments.sql")) {
            jdbc.execute(Files.readString(Path.of("../Hotel_Database/sql", file)));
        }
    }

    private static void migration(String db, String... files) throws Exception {
        var jdbc = new JdbcTemplate(source(db));
        for (String file : files) {
            try (var in = SchemaCompatibilityCheckTest.class.getResourceAsStream("/db/migration/" + file)) {
                jdbc.execute(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    @Test
    void canonicalStartupNamesTheMissingHoldNoticeNoShowPolicyOrServiceGroupMigration(){
        assertTrue(problems("full_schema",true,true).isEmpty(),problems("full_schema",true,true).toString());
        for(var expected:java.util.Map.of("no_hold_expiry_notice","V37__hold_expiry_notice.sql","no_no_show_policy","V38__room_type_no_show_policy.sql",
                "no_service_group_unique","V39__service_name_unique_per_group.sql").entrySet()){
            var found=problems(expected.getKey(),true,true);
            assertEquals(1,found.size(),found.toString());assertTrue(found.get(0).contains(expected.getValue()),found.toString());
            assertTrue(problems(expected.getKey(),false,true).isEmpty());
        }
        checkOn("no_hold_expiry_notice").withPropertyValues("hotel.booking.canonical-enabled=true").run(context->{
            assertNotNull(context.getStartupFailure());assertTrue(rootMessage(context.getStartupFailure()).contains("V37"));
        });
    }

    @Test
    void walkInRefusesTheOldMandatoryEmailSnapshotOnlyWhenCanonicalIsEnabled(){
        assertTrue(problems("mandatory_walkin_email",true,true).stream().anyMatch(p->p.contains("V32")));
        assertTrue(problems("mandatory_walkin_email",false,true).isEmpty());
    }

    @Test
    void roomDeactivationRejectsAnInventoryFunctionThatStillDeductsInactiveMaintenanceRooms(){
        assertTrue(problems("inventory_without_inactive_filter",true,true).stream().anyMatch(p->p.contains("V33")));
        assertTrue(problems("inventory_without_inactive_filter",false,true).isEmpty());
    }

    private static List<String> problems(String db, boolean canonical, boolean basic) {
        return problems(db, SchemaCompatibilityCheck.OPERATIONAL, canonical, basic);
    }

    private static List<String> problems(String db, String mode, boolean canonical, boolean basic) {
        var dataSource = new org.springframework.jdbc.datasource.SingleConnectionDataSource(
                pg.getJdbcUrl("postgres", db), "postgres", "", true);
        try {
            return SchemaCompatibilityCheck.problems(new SchemaCapabilities(new JdbcTemplate(dataSource)), mode, canonical, basic);
        } finally {
            dataSource.destroy();
        }
    }

    @Test
    void disabledOrMissingPolicySnapshotPreventsCanonicalStartup() {
        var jdbc=new JdbcTemplate(source("no_policy_snapshot"));
        jdbc.execute("ALTER TABLE hotel.reservation_details DISABLE TRIGGER snapshot_cancellation_policy");
        var missing=problems("no_policy_snapshot",true,true);
        assertEquals(1,missing.size());assertTrue(missing.get(0).contains("V16"),missing.toString());
        assertEquals(List.of(),problems("no_policy_snapshot",false,true));
        jdbc.execute("DROP TRIGGER snapshot_cancellation_policy ON hotel.reservation_details");
        checkOn("no_policy_snapshot").withPropertyValues("hotel.booking.canonical-enabled=true").run(context->{
            assertNotNull(context.getStartupFailure());assertTrue(rootMessage(context.getStartupFailure()).contains("V16"));
        });
    }

    @Test
    void disabledCancellationGuardsPreventCanonicalStartup() {
        var jdbc=new JdbcTemplate(source("no_cancellation_guards"));
        jdbc.execute("ALTER TABLE hotel.reservation_cancellations DISABLE TRIGGER guard_cancellation_outcome");
        var missing=problems("no_cancellation_guards",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V17"));
        jdbc.execute("ALTER TABLE hotel.reservation_cancellations ENABLE TRIGGER guard_cancellation_outcome");
        jdbc.execute("ALTER TABLE hotel.refunds DISABLE TRIGGER guard_cancellation_refund");
        missing=problems("no_cancellation_guards",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V17"));
        assertEquals(List.of(),problems("no_cancellation_guards",false,true));
    }

    @Test
    void mandatoryCancellationReasonIsRejectedForCanonicalUc10() {
        var missing=problems("mandatory_cancel_reason",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V19"));
        assertEquals(List.of(),problems("mandatory_cancel_reason",false,true));
    }

    @Test
    void serviceCatalogueRequiresVersionAndNormalizedGroupNameIndex(){
        var jdbc=new JdbcTemplate(source("no_service_catalogue"));
        jdbc.execute("DROP INDEX hotel.uq_services_normalized_name");
        var missing=problems("no_service_catalogue",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V24"));
        assertEquals(List.of(),problems("no_service_catalogue",false,true));
        jdbc.execute("ALTER TABLE hotel.services DROP COLUMN version");
        missing=problems("no_service_catalogue",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V24"));
    }

    @Test
    void auditHistoryRequiresAppendOnlyGuards(){
        var jdbc=new JdbcTemplate(source("no_audit_guards"));
        jdbc.execute("DROP TRIGGER guard_audit_history ON hotel.audit_logs");
        var missing=problems("no_audit_guards",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V25"));
        assertEquals(List.of(),problems("no_audit_guards",false,true));
    }

    @Test
    void securityAuditNeedsIpAndSupportsUnknownLoginTargets(){
        var jdbc=new JdbcTemplate(source("no_security_audit_context"));
        jdbc.execute("ALTER TABLE hotel.account_audit_logs DROP COLUMN ip");
        var missing=problems("no_security_audit_context",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V26"));
        assertEquals(List.of(),problems("no_security_audit_context",false,true));
        jdbc.execute("ALTER TABLE hotel.account_audit_logs ADD COLUMN ip inet");
        jdbc.execute("ALTER TABLE hotel.account_audit_logs ALTER COLUMN target_account_id SET NOT NULL");
        missing=problems("no_security_audit_context",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V26"));
    }

    @Test
    void promotionManagementNeedsOptimisticVersion(){
        var jdbc=new JdbcTemplate(source("no_promotion_management"));
        jdbc.execute("ALTER TABLE hotel.promotions DROP COLUMN version");
        var missing=problems("no_promotion_management",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V27"));
        assertEquals(List.of(),problems("no_promotion_management",false,true));
    }

    @Test
    void seasonalPricingNeedsHistoryVersionAndExpiryMetadata(){
        var jdbc=new JdbcTemplate(source("no_seasonal_price_management"));
        jdbc.execute("ALTER TABLE hotel.pricing_rules DROP COLUMN replaces_rule_id");
        var missing=problems("no_seasonal_price_management",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V28"));
        assertEquals(List.of(),problems("no_seasonal_price_management",false,true));
        jdbc.execute("ALTER TABLE hotel.pricing_rules ADD COLUMN replaces_rule_id bigint");
        jdbc.execute("ALTER TABLE hotel.pricing_rules DROP CONSTRAINT ck_pricing_expired_inactive");
        missing=problems("no_seasonal_price_management",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V28"));
    }

    @Test
    void maintenanceNeedsLifecycleMetadataAndImmutableHistory(){
        var jdbc=new JdbcTemplate(source("no_maintenance_management"));
        jdbc.execute("ALTER TABLE hotel.room_maintenance DROP COLUMN started_at");
        var missing=problems("no_maintenance_management",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V29"));
        assertEquals(List.of(),problems("no_maintenance_management",false,true));
        jdbc.execute("ALTER TABLE hotel.room_maintenance ADD COLUMN started_at timestamptz");
        jdbc.execute("ALTER TABLE hotel.room_maintenance DISABLE TRIGGER guard_maintenance_history");
        missing=problems("no_maintenance_management",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V29"));
    }

    @Test
    void branchManagementRequiresVersionAndNormalizedNameIndex(){
        var jdbc=new JdbcTemplate(source("no_branch_management"));
        jdbc.execute("DROP INDEX hotel.uq_branches_name_normalized");
        var missing=problems("no_branch_management",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V23"));
        assertEquals(List.of(),problems("no_branch_management",false,true));
        jdbc.execute("ALTER TABLE hotel.branches DROP COLUMN version");
        missing=problems("no_branch_management",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V23"));
    }

    @Test
    void changesRequireImmutableDiscountHoldAndHistorySnapshots() {
        var jdbc=new JdbcTemplate(source("no_change_snapshots"));
        for(var guard:List.of("hotel.reservations DISABLE TRIGGER guard_original_discount",
                "hotel.booking_hold_requests DISABLE TRIGGER snapshot_hold_request",
                "hotel.reservation_changes DISABLE TRIGGER guard_change_history",
                "hotel.reservation_change_refunds DISABLE TRIGGER guard_change_refund_link")) {
            jdbc.execute("ALTER TABLE "+guard);
            var missing=problems("no_change_snapshots",true,true);
            assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V18"));
            assertEquals(List.of(),problems("no_change_snapshots",false,true));
            jdbc.execute("ALTER TABLE "+guard.replace("DISABLE","ENABLE"));
        }
        jdbc.execute("DROP TABLE hotel.reservation_change_refunds; DROP TABLE hotel.reservation_changes");
        var missing=problems("no_change_snapshots",true,true);
        assertEquals(1,missing.size(),missing.toString());assertTrue(missing.get(0).contains("V18"));
    }

    @Test
    void canonicalCancellationRequiresItsOutcomeAndNoticeTables() {
        var missing=problems("no_cancellation",true,true);
        assertEquals(2,missing.size(),missing.toString());
        assertTrue(missing.stream().allMatch(p->p.contains("V17__reservation_cancellation.sql")),missing.toString());
        assertEquals(List.of(),problems("no_cancellation",false,true));
    }

    @Test
    void fullyMigratedSchemaSupportsEveryMode() {
        assertEquals(List.of(), problems("full_schema", true, true));
        assertEquals(List.of(), problems("full_schema", true, false));
        assertEquals(List.of(), problems("full_schema", false, true));
    }

    @Test
    void canonicalWithoutV11IsRejectedWithTheMigrationToApply() {
        var missing = problems("v13_without_v11", true, true);
        assertTrue(missing.stream().anyMatch(p -> p.contains("account_user_links") && p.contains("V11")), missing.toString());
        assertTrue(missing.stream().anyMatch(p -> p.contains("booking_hold_requests") && p.contains("V11")), missing.toString());
        // Legacy mode does not need the V11 bridge.
        assertEquals(List.of(), problems("v13_without_v11", false, true));
    }

    @Test
    void accountTablesWithoutV13AreRejectedInEveryMode() {
        var legacy = problems("v10_schema", false, true);
        assertTrue(legacy.stream().allMatch(p -> p.contains("V13") || p.contains("V14")), legacy.toString());
        assertTrue(legacy.stream().anyMatch(p -> p.contains("token_version")), legacy.toString());
        var canonical = problems("v10_schema", true, true);
        assertTrue(canonical.stream().anyMatch(p -> p.contains("V11")), canonical.toString());
    }

    @Test
    void reportOnlyDatabaseStartsOnlyInReportOnlyMode() {
        assertEquals(List.of(), problems("report_only", SchemaCompatibilityCheck.REPORT_ONLY, false, true));
        var operational = problems("report_only", false, true);
        long missing = SchemaCompatibilityCheck.OPERATIONAL_TABLES.values().stream()
                .filter(script -> !"01_schema.sql".equals(script)).count();
        assertEquals(missing, operational.size(), operational.toString());
        assertTrue(operational.stream().allMatch(p -> p.contains(" is missing: Payment and Checkout need it")), operational.toString());
        // No duplicate "lacks outbox worker columns" for a table that is missing altogether.
        assertTrue(operational.stream().noneMatch(p -> p.contains("lacks outbox worker columns")), operational.toString());
    }

    @Test
    void missingTableAndMissingV12AreReportedSeparately() {
        for (String table : OPERATIONAL_TABLES) {
            var missing = problems("missing_" + table, false, true);
            assertEquals(1, missing.size(), missing.toString());
            assertTrue(missing.get(0).startsWith("hotel." + table + " is missing"), missing.get(0));
            assertTrue(missing.get(0).contains("V8__hotel_operations_baseline.sql"), missing.get(0));
        }
        // All tables present, V12 skipped: only V12 objects are reported, in both modes.
        for (String mode : List.of(SchemaCompatibilityCheck.OPERATIONAL, SchemaCompatibilityCheck.REPORT_ONLY)) {
            var v12 = problems("v13_without_v12", mode, false, true);
            assertEquals(3, v12.size(), v12.toString());
            assertTrue(v12.stream().allMatch(p -> p.contains("V12__payment_expiry_and_outbox.sql")), v12.toString());
        }
    }

    @Test
    void paymentSchemaWithoutV12IsRejectedEvenWhenV11AndV13ArePresent() {
        for (boolean canonical : List.of(true, false)) {
            var missing = problems("v13_without_v12", canonical, true);
            assertFalse(missing.isEmpty());
            // Only V12 objects are reported; the V11 and V13 markers are satisfied.
            assertTrue(missing.stream().allMatch(p -> p.contains("V12")), missing.toString());
            assertTrue(missing.stream().anyMatch(p -> p.contains("hotel.release_payment_selections(bigint)")), missing.toString());
            for (String table : List.of("booking_confirmation_requests", "invoice_delivery_requests")) {
                assertTrue(missing.stream().anyMatch(p -> p.contains("hotel." + table)
                        && p.contains("attempts, next_attempt_at, locked_until, last_error, sent_at")), missing.toString());
            }
        }
    }

    @Test
    void cancellationBodyWithoutTheReleaseStepIsRejected() {
        var missing = problems("v12_reverted", false, true);
        assertEquals(1, missing.size(), missing.toString());
        assertTrue(missing.get(0).contains("hotel.cancel_reservation(bigint,text)") && missing.get(0).contains("V12"), missing.get(0));
    }

    @Test
    void schemaWithoutV12StopsStartupWithFlywayDisabled() {
        new ApplicationContextRunner()
                .withBean(JdbcTemplate.class, () -> new JdbcTemplate(source("v13_without_v12")))
                .withBean(SchemaCapabilities.class)
                .withBean(SchemaCompatibilityCheck.class)
                .withPropertyValues("spring.flyway.enabled=false", "hotel.booking.canonical-enabled=false")
                .run(context -> {
                    assertNotNull(context.getStartupFailure());
                    String message = context.getStartupFailure().getMessage();
                    assertTrue(message.contains("release_payment_selections") && message.contains("V12__payment_expiry_and_outbox.sql"),
                            message);
                });
        new ApplicationContextRunner()
                .withBean(JdbcTemplate.class, () -> new JdbcTemplate(source("report_only")))
                .withBean(SchemaCapabilities.class)
                .withBean(SchemaCompatibilityCheck.class)
                .withPropertyValues("hotel.schema.mode=report-only")
                .run(context -> assertNull(context.getStartupFailure()));
    }

    @Test
    void basicCannotBeDisabledWithoutLinkedBearerAuthentication() {
        var config = problems("full_schema", false, false);
        assertEquals(1, config.size());
        assertTrue(config.get(0).contains("HOTEL_BASIC_AUTH_ENABLED=false"));
    }

    @Test
    void incompatibleSchemaStopsTheApplicationContext() {
        new ApplicationContextRunner()
                .withBean(DataSource.class, () -> source("v13_without_v11"))
                .withBean(JdbcTemplate.class, () -> new JdbcTemplate(source("v13_without_v11")))
                .withBean(SchemaCapabilities.class)
                .withBean(SchemaCompatibilityCheck.class)
                .withPropertyValues("hotel.booking.canonical-enabled=true")
                .run(context -> {
                    assertNotNull(context.getStartupFailure());
                    assertTrue(context.getStartupFailure().getMessage().contains("apply Flyway V11"),
                            context.getStartupFailure().getMessage());
                });
        new ApplicationContextRunner()
                .withBean(JdbcTemplate.class, () -> new JdbcTemplate(source("v13_without_v11")))
                .withBean(SchemaCapabilities.class)
                .withBean(SchemaCompatibilityCheck.class)
                .withPropertyValues("hotel.booking.canonical-enabled=false")
                .run(context -> assertNull(context.getStartupFailure()));
    }
}
