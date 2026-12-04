package com.Hotel.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Fails start-up when the enabled features need schema objects that are missing. Runs after every
 * singleton, including the Flyway initializer, so it sees the schema Flyway produced. It reads the
 * catalog instead of trusting HOTEL_FLYWAY_ENABLED or flyway_schema_history, because an operator may
 * have migrated by CLI, skipped a version, or re-run an older SQL script over a migrated function.
 *
 * <p>The schema mode comes from configuration ({@code hotel.schema.mode}, HOTEL_SCHEMA_MODE), never from
 * the tables that happen to exist:
 * <ul>
 * <li>{@code operational} (default): every table Payment and Checkout use must exist ({@link #OPERATIONAL_TABLES}).</li>
 * <li>{@code report-only} (set by the {@code report-demo} profile): a database built for reports only
 * (01_schema.sql plus report data) may lack the Payment, stay-contract and outbox tables. Objects that are
 * present are still checked, and canonical booking (which leads into Payment) is refused.</li>
 * </ul>
 */
@Component
public class SchemaCompatibilityCheck implements SmartInitializingSingleton {
    public static final String OPERATIONAL = "operational";
    public static final String REPORT_ONLY = "report-only";

    /** Columns NotificationDispatcher needs to claim a lease, retry and fence its final update (V12). */
    static final List<String> WORKER_COLUMNS =
            List.of("attempts", "next_attempt_at", "locked_until", "last_error", "sent_at");
    private static final String V12 = " (apply Flyway V12__payment_expiry_and_outbox.sql)";
    private static final String BASELINE = "Flyway V8__hotel_operations_baseline.sql (or Hotel_Database/sql/";

    /**
     * Tables read or written by Payment (PaymentRepository) and Checkout (JdbcStayRepository checkout, billing,
     * refund and invoice delivery), with the delivered script that creates each one. Flyway V8 contains all of
     * them; on a database migrated by CLI the operator applies the script named in the message.
     */
    static final Map<String, String> OPERATIONAL_TABLES = operationalTables();

    private static Map<String, String> operationalTables() {
        Map<String, String> tables = new LinkedHashMap<>();
        for (String table : List.of("branches", "roles", "users", "customers", "room_types", "rooms",
                "room_maintenance", "pricing_rules", "promotions", "promotion_usages", "reservation_nights", "services",
                "service_usages", "audit_logs", "reservations", "reservation_details", "room_assignments", "payments", "refunds",
                "invoices", "invoice_lines", "extra_charges")) {
            tables.put(table, "01_schema.sql");
        }
        for (String table : List.of("stay_guests", "assignment_nightly_rates", "stay_inventory_movements", "invoice_delivery_requests")) {
            tables.put(table, "06_stay_contracts.sql");
        }
        for (String table : List.of("payment_intents", "booking_confirmation_requests")) {
            tables.put(table, "07_payment.sql");
        }
        tables.put("invoice_adjustments", "08_invoice_adjustments.sql");
        return java.util.Collections.unmodifiableMap(tables);
    }

    private final SchemaCapabilities schema;
    private final String mode;
    private final boolean canonical;
    private final boolean basicAuth;

    public SchemaCompatibilityCheck(SchemaCapabilities schema,
                                    @Value("${hotel.schema.mode:" + OPERATIONAL + "}") String mode,
                                    @Value("${hotel.booking.canonical-enabled:false}") boolean canonical,
                                    @Value("${hotel.security.basic-auth-enabled:true}") boolean basicAuth) {
        this.schema = schema;
        this.mode = mode;
        this.canonical = canonical;
        this.basicAuth = basicAuth;
    }

    @Override
    public void afterSingletonsInstantiated() {
        List<String> problems = problems(schema, mode, canonical, basicAuth);
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Backend configuration is not compatible with the database schema: "
                    + String.join("; ", problems));
        }
    }

    public static List<String> problems(SchemaCapabilities schema, String mode, boolean canonical, boolean basicAuth) {
        List<String> problems = new ArrayList<>();
        if (!OPERATIONAL.equals(mode) && !REPORT_ONLY.equals(mode)) {
            problems.add("hotel.schema.mode must be '" + OPERATIONAL + "' or '" + REPORT_ONLY + "' (was '" + mode + "')");
            return problems;
        }
        if (OPERATIONAL.equals(mode)) {
            OPERATIONAL_TABLES.forEach((table, script) -> {
                if (!schema.hasTable(table)) {
                    problems.add("hotel." + table + " is missing: Payment and Checkout need it (apply " + BASELINE + script
                            + "), then Flyway V12__payment_expiry_and_outbox.sql)");
                }
            });
        } else if (canonical) {
            problems.add("hotel.schema.mode=report-only cannot be combined with HOTEL_CANONICAL_BOOKING_ENABLED=true:"
                    + " canonical holds continue in Payment, which report-only databases do not provide");
        }
        paymentAndOutbox(schema, problems);
        if (canonical) {
            if(!schema.hasTable("amenity_bookings"))
                problems.add("Guest amenity history needs Flyway V40__amenity_booking_history.sql");
            if(!schema.hasTable("role_registration_requests"))
                problems.add("Role approval requests need Flyway V41__role_registration_requests.sql");
            if((schema.hasTable("services")&&(!schema.hasColumn("services","service_group")
                    ||!schema.hasConstraint("services","services_service_group_valid")))
                    ||(schema.hasTable("promotions")&&(!schema.hasColumn("promotions","customer_scope")
                    ||!schema.hasConstraint("promotions","promotions_customer_scope_valid")))
                    ||(schema.hasTable("stay_guests")&&!schema.hasColumn("stay_guests","verification_valid"))
                    ||(schema.hasTable("reservations")&&!schema.hasTrigger("reservations","guard_active_reservation_branch")))
                problems.add("Open reservation, service and promotion rules need Flyway V35__open_oc_business_rules.sql");
            if(!schema.hasTable("support_requests"))problems.add("Canonical support requests need hotel.support_requests (apply Flyway V8 / Hotel_Database/sql/01_schema.sql)");
            if(!schema.hasTable("reviews")||!schema.hasColumn("reviews","location_score")||!schema.hasColumn("reviews","amenities_score")
                    ||!schema.hasConstraint("reviews","ck_reviews_location_score")||!schema.hasConstraint("reviews","ck_reviews_amenities_score"))
                problems.add("Canonical review criteria need Flyway V31__review_criteria.sql");
            if(!schema.hasTable("room_issues") || !schema.hasTrigger("room_issues","guard_room_issue_history"))
                problems.add("Canonical housekeeping issues need Flyway V30__housekeeping_room_issues.sql");
            if(schema.hasTable("room_maintenance")&&(!schema.hasColumn("room_maintenance","version")
                    ||!schema.hasColumn("room_maintenance","started_at")||!schema.hasColumn("room_maintenance","closed_by")
                    ||!schema.hasColumn("room_maintenance","close_kind")||!schema.hasTrigger("room_maintenance","guard_maintenance_history")))
                problems.add("Canonical maintenance management needs Flyway V29__room_maintenance_management.sql");
            if(schema.hasTable("pricing_rules")&&(!schema.hasColumn("pricing_rules","version")
                    ||!schema.hasColumn("pricing_rules","replaces_rule_id")||!schema.hasColumn("pricing_rules","expired_at")
                    ||!schema.hasConstraint("pricing_rules","ck_pricing_expired_inactive")))
                problems.add("Canonical seasonal price management needs Flyway V28__seasonal_price_management.sql");
            if(schema.hasTable("promotions")&&!schema.hasColumn("promotions","version"))
                problems.add("Canonical promotion management needs Flyway V27__promotion_management.sql");
            if(schema.hasTable("account_audit_logs") && (!schema.hasColumn("account_audit_logs","ip")
                    || !schema.columnAllowsNull("account_audit_logs","target_account_id")))
                problems.add("Canonical authentication audit needs Flyway V26__security_audit_context.sql");
            if(schema.hasTable("audit_logs") && (!schema.hasTrigger("audit_logs","guard_audit_history")
                    || !schema.hasTrigger("account_audit_logs","guard_account_audit_history")))
                problems.add("Canonical audit history needs Flyway V25__append_only_audit.sql");
            if(schema.hasTable("services") && (!schema.hasColumn("services","version") || !schema.hasValidIndex("uq_services_normalized_name")))
                problems.add("Canonical service catalogue needs Flyway V24__service_catalogue_management.sql");
            if(schema.hasTable("branches") && (!schema.hasColumn("branches","version") || !schema.hasValidIndex("uq_branches_name_normalized")))problems.add("Canonical branch management needs Flyway V23__branch_management.sql");
            if(!schema.hasTable("no_show_outcomes") || !schema.hasTable("no_show_refunds")) {
                problems.add("Canonical no-show refund handling needs Flyway V22__no_show_processing.sql");
            }
            if(schema.hasTable("reservations") && !schema.hasColumn("reservations","arrival_deadline")) {
                problems.add("Canonical late arrival extension needs Flyway V21__late_arrival_deadline.sql");
            }
            if(schema.hasTable("reservation_guest_contacts") && !schema.columnAllowsNull("reservation_guest_contacts","email"))
                problems.add("Canonical walk-in contact needs Flyway V32__walk_in_optional_contact_email.sql");
            if(schema.hasFunction("available_count(bigint,date)") && !schema.functionCalls("available_count(bigint,date)","r.active AND r.deleted_at IS NULL AND m.active"))
                problems.add("Canonical room deactivation inventory needs Flyway V33__inactive_room_inventory.sql");
            if(schema.hasTable("room_types") && (!schema.hasColumn("room_types","version") || !schema.hasConstraint("room_types","ck_room_type_version")))
                problems.add("Canonical room catalogue needs Flyway V34__room_catalogue_version.sql");
            if(!schema.hasTable("reservation_guest_contacts") || !schema.hasTable("promotion_room_types")
                    || (schema.hasTable("reservations") && !schema.hasColumn("reservations","booking_payment_mode"))
                    || (schema.hasTable("booking_hold_requests") && (!schema.hasColumn("booking_hold_requests","request_kind")
                        || !schema.hasColumn("booking_hold_requests","confirmation_hash") || !schema.hasColumn("booking_hold_requests","confirmation_response")
                        || !schema.hasTrigger("booking_hold_requests","guard_confirmation_request")))) {
                problems.add("Canonical booking confirmation needs Flyway V20__booking_confirmation.sql");
            }
            if(schema.hasTable("reservation_cancellations") && schema.hasConstraint("reservation_cancellations","reservation_cancellations_reason_check")) {
                problems.add("UC10 cancellation reason is optional (apply Flyway V19__optional_cancellation_reason.sql)");
            }
            if(!schema.hasTable("reservation_changes") || !schema.hasTable("reservation_change_refunds")
                    || (schema.hasTable("reservation_changes") && !schema.hasTrigger("reservation_changes","guard_change_history"))
                    || (schema.hasTable("reservation_change_refunds") && (!schema.hasTrigger("reservation_change_refunds","guard_change_refund_link")
                        || !schema.hasTrigger("reservation_change_refunds","guard_change_refund_history")))
                    || (schema.hasTable("reservations") && (!schema.hasColumn("reservations","original_discount_amount")
                        || !schema.hasTrigger("reservations","guard_original_discount")))
                    || (schema.hasTable("booking_hold_requests") && (!schema.hasColumn("booking_hold_requests","initial_request")
                        || !schema.hasTrigger("booking_hold_requests","snapshot_hold_request")))) {
                problems.add("Canonical reservation changes need Flyway V18__reservation_changes.sql");
            }
            for(String table:List.of("reservation_cancellations","reservation_notice_requests")) {
                if(!schema.hasTable(table))problems.add("Canonical cancellation needs hotel."+table+" (apply Flyway V17__reservation_cancellation.sql)");
            }
            if(schema.hasTable("reservation_cancellations") && (!schema.hasTrigger("reservation_cancellations","guard_cancellation_outcome")
                    || (schema.hasTable("refunds") && !schema.hasTrigger("refunds","guard_cancellation_refund")))) {
                problems.add("Canonical cancellation needs enabled outcome/refund guards (apply Flyway V17__reservation_cancellation.sql)");
            }
            if(!schema.hasTable("room_cancellation_policies") || (schema.hasTable("reservation_details")
                    && (!schema.hasColumn("reservation_details","free_cancel_hours")
                        || !schema.hasColumn("reservation_details","cancellation_fee_percent")
                        || !schema.hasTrigger("reservation_details","snapshot_cancellation_policy")))
                    || !schema.hasFunction("snapshot_cancellation_policy()")) {
                problems.add("Canonical reservation details need Flyway V16__cancellation_policy_snapshot.sql");
            }
            if(schema.hasTable("room_types")&&!schema.hasTrigger("room_types","default_room_cancellation_policy"))
                problems.add("Canonical cancellation defaults need Flyway V36__cancellation_policy_defaults.sql");
            if(schema.hasTable("reservation_notice_requests")&&!schema.functionCalls("expire_holds()","reservation_notice_requests"))
                problems.add("Hold-expiry customer notices need Flyway V37__hold_expiry_notice.sql");
            if(!schema.hasTable("room_no_show_policies") || (schema.hasTable("reservation_details")
                    && (!schema.hasColumn("reservation_details","no_show_fee_nights")
                        || !schema.hasTrigger("reservation_details","snapshot_no_show_policy"))))
                problems.add("Room-type no-show policies need Flyway V38__room_type_no_show_policy.sql");
            if(schema.hasTable("services") && !schema.hasValidIndex("uq_services_group_name"))
                problems.add("Service names unique per canonical group need Flyway V39__service_name_unique_per_group.sql");
            if (schema.hasTable("room_types") && (!schema.hasColumn("room_types", "view_description")
                    || !schema.hasColumn("room_types", "images"))) {
                problems.add("Canonical room search needs Flyway V15__room_description.sql");
            }
            for (String table : List.of("account", "account_user_links", "booking_hold_requests")) {
                if (!schema.hasTable(table)) {
                    problems.add("HOTEL_CANONICAL_BOOKING_ENABLED=true needs hotel." + table
                            + " (apply Flyway V11, after V9)");
                }
            }
            if (!schema.hasTable("account_link_reviews")) {
                problems.add("HOTEL_CANONICAL_BOOKING_ENABLED=true needs hotel.account_link_reviews (apply Flyway V13)");
            }
        }
        if (schema.hasTable("account")) {
            if (!schema.hasColumn("account", "token_version")) {
                problems.add("hotel.account.token_version is missing (apply Flyway V13)");
            }
            for (String table : List.of("account_audit_logs", "account_email_outbox")) {
                if (!schema.hasTable(table)) {
                    problems.add("hotel." + table + " is missing (apply Flyway V13)");
                }
            }
            if (!schema.hasColumn("account", "dia_chi") || !schema.hasColumn("account", "quoc_tich")
                    || (schema.hasTable("verification_token") && !schema.hasColumn("verification_token", "pending_email"))
                    || (schema.hasTable("customers") && !schema.hasColumn("customers", "address"))) {
                problems.add("Account profile/email changes need Flyway V14__account_profile_changes.sql");
            }
        }
        if (!basicAuth && !canonical) {
            problems.add("HOTEL_BASIC_AUTH_ENABLED=false needs HOTEL_CANONICAL_BOOKING_ENABLED=true:"
                    + " business APIs would have no authentication mechanism");
        }
        return problems;
    }

    /**
     * #1 and #14. With Payment installed (07_payment.sql), cancellation and hold expiry must release ACTIVE
     * payment selections; every delivery outbox needs the worker columns. Each object is checked directly,
     * so a schema that has V11 and V13 but skipped V12 is still rejected. A missing table is reported above
     * (operational mode) and is not reported a second time as missing columns.
     */
    private static void paymentAndOutbox(SchemaCapabilities schema, List<String> problems) {
        if (schema.hasTable("payment_intents")) {
            if (!schema.hasFunction("release_payment_selections(bigint)")) {
                problems.add("function hotel.release_payment_selections(bigint) is missing, so a cancelled or expired"
                        + " hold keeps its ACTIVE payment selection" + V12);
            } else if (!schema.functionCalls("cancel_reservation(bigint,text)", "release_payment_selections")) {
                problems.add("function hotel.cancel_reservation(bigint,text) does not call"
                        + " hotel.release_payment_selections (pre-V12 body, e.g. after re-running 02_operations.sql)" + V12);
            }
            if (!schema.functionCalls("expire_holds()", "cancel_reservation")) {
                problems.add("function hotel.expire_holds() is missing or does not cancel through"
                        + " hotel.cancel_reservation (apply Hotel_Database/sql/02_operations.sql, then Flyway V12)");
            }
        }
        for (String table : List.of("booking_confirmation_requests", "invoice_delivery_requests", "reservation_notice_requests")) {
            if (!schema.hasTable(table)) {
                continue;
            }
            List<String> missing = WORKER_COLUMNS.stream().filter(column -> !schema.hasColumn(table, column)).toList();
            if (!missing.isEmpty()) {
                problems.add("hotel." + table + " lacks outbox worker columns " + String.join(", ", missing)
                        + ("reservation_notice_requests".equals(table)?" (apply Flyway V17__reservation_cancellation.sql)":V12));
            }
        }
    }
}
