package com.Hotel.config;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import com.Hotel.Module_DatPhong.service.StayLengthPolicy;

/** Defaults resolved from the real application*.yaml files for each profile. */
class ProfileDefaultsTest {
    private ApplicationContextRunner runner(String profile) {
        var runner = new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
                .withBean(MockPaymentPolicy.class)
                .withBean(StayLengthPolicy.class);
        return profile == null ? runner : runner.withPropertyValues("spring.profiles.active=" + profile);
    }

    @Test
    void productionProfileDisablesSimulatedPaymentsByDefault() {
        runner("production").run(context -> assertFalse(context.getBean(MockPaymentPolicy.class).enabled()));
        runner("production").withPropertyValues("hotel.payment.mock-methods-enabled=true")
                .run(context -> assertTrue(context.getBean(MockPaymentPolicy.class).enabled()));
        for (String profile : new String[] {null, "development", "report-demo"}) {
            runner(profile).run(context -> assertTrue(context.getBean(MockPaymentPolicy.class).enabled(), profile));
        }
        var policy = new MockPaymentPolicy(false);
        assertTrue(policy.allows("CASH"));
        assertFalse(policy.allows("MOCK_QR"));
        assertFalse(policy.allows("MOCK_CARD"));
    }

    @Test
    void smtpTimeoutsAreFiniteInEveryProfile() {
        for (String profile : new String[] {null, "development", "production", "report-demo"}) {
            runner(profile).run(context -> {
                var properties = ((JavaMailSenderImpl) context.getBean(org.springframework.mail.javamail.JavaMailSender.class))
                        .getJavaMailProperties();
                for (String key : List.of("mail.smtp.connectiontimeout", "mail.smtp.timeout", "mail.smtp.writetimeout")) {
                    long value = Long.parseLong(properties.getProperty(key));
                    assertTrue(value > 0 && value <= 60_000, profile + " " + key + "=" + value);
                }
            });
        }
    }

    @Test
    void onlyTheReportDemoProfileStartsInReportOnlySchemaMode() {
        for (String profile : new String[] {null, "development", "production"}) {
            runner(profile).run(context -> assertEquals(SchemaCompatibilityCheck.OPERATIONAL,
                    context.getEnvironment().getProperty("hotel.schema.mode"), String.valueOf(profile)));
        }
        runner("report-demo").run(context -> assertEquals(SchemaCompatibilityCheck.REPORT_ONLY,
                context.getEnvironment().getProperty("hotel.schema.mode")));
    }

    @Test
    void reportOnlyNeverRunsOperationalExpiryEvenWhenExplicitlyEnabled() {
        var jdbc = org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
        for (String profile : new String[] {null, "report-demo"}) {
            runner(profile).withBean(org.springframework.jdbc.core.JdbcTemplate.class, () -> jdbc)
                    .withUserConfiguration(com.Hotel.Module_Payment.service.PaymentHoldExpiryJob.class)
                    .withPropertyValues("hotel.payment.expiry-enabled=true")
                    .run(context -> assertEquals(profile == null,
                            context.containsBean("paymentHoldExpiryJob")));
        }
        runner(null).withBean(org.springframework.jdbc.core.JdbcTemplate.class, () -> jdbc)
                .withUserConfiguration(com.Hotel.Module_Payment.service.PaymentHoldExpiryJob.class)
                .withPropertyValues("hotel.schema.mode=report-only", "hotel.payment.expiry-enabled=true")
                .run(context -> assertFalse(context.containsBean("paymentHoldExpiryJob")));
    }

    @Test
    void legacyExpiryDoesNotWriteInReportOnlyMode() {
        var reservations=org.mockito.Mockito.mock(com.Hotel.Module_DatPhong.repository.ReservationRepository.class);
        var service=new com.Hotel.Module_DatPhong.service.BookingService(
                org.mockito.Mockito.mock(org.redisson.api.RedissonClient.class),reservations,
                org.mockito.Mockito.mock(com.Hotel.Module_DatPhong.repository.RoomTypeRepository.class),new MockPaymentPolicy(true));
        org.springframework.test.util.ReflectionTestUtils.setField(service,"schemaMode","report-only");
        service.cleanUpExpiredReservations();
        org.mockito.Mockito.verifyNoInteractions(reservations);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"schemaMode","operational");
        service.cleanUpExpiredReservations();
        org.mockito.Mockito.verify(reservations).cancelExpiredReservations(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void stayLimitDefaultsToNinetyNights() {
        runner(null).run(context -> assertEquals(90, context.getBean(StayLengthPolicy.class).maxNights()));
        runner(null).withPropertyValues("hotel.booking.max-nights=0")
                .run(context -> assertNotNull(context.getStartupFailure()));
    }

    @Test
    void seasonalExpiryRequiresCanonicalOperationalModeAndCanBeDisabled(){
        var service=org.mockito.Mockito.mock(com.Hotel.Module_GiaPhong.service.PriceManagementService.class);
        for(String[] settings:new String[][]{
            {"hotel.booking.canonical-enabled=true","hotel.schema.mode=operational"},
            {"hotel.booking.canonical-enabled=true","hotel.schema.mode=report-only","hotel.pricing.expiry-enabled=true"},
            {"hotel.booking.canonical-enabled=false","hotel.schema.mode=operational","hotel.pricing.expiry-enabled=true"},
            {"hotel.booking.canonical-enabled=true","hotel.schema.mode=operational","hotel.pricing.expiry-enabled=false"}}){
            runner(null).withBean(com.Hotel.Module_GiaPhong.service.PriceManagementService.class,()->service)
                .withUserConfiguration(com.Hotel.Module_GiaPhong.service.PriceExpiryJob.class).withPropertyValues(settings)
                .run(context->assertEquals(settings.length==2,context.containsBean("priceExpiryJob")));
        }
        org.mockito.Mockito.verifyNoInteractions(service);
    }

    @Test
    void maintenanceLifecycleNeverRunsForLegacyOrReportOnlyModes(){
        var service=org.mockito.Mockito.mock(com.Hotel.Module_BaoTri.service.MaintenanceService.class);
        var repository=org.mockito.Mockito.mock(com.Hotel.Module_BaoTri.repository.MaintenanceRepository.class);
        for(String[] settings:new String[][]{
            {"hotel.booking.canonical-enabled=true","hotel.schema.mode=operational"},
            {"hotel.booking.canonical-enabled=true","hotel.schema.mode=report-only","hotel.maintenance.lifecycle-enabled=true"},
            {"hotel.booking.canonical-enabled=false","hotel.schema.mode=operational","hotel.maintenance.lifecycle-enabled=true"},
            {"hotel.booking.canonical-enabled=true","hotel.schema.mode=operational","hotel.maintenance.lifecycle-enabled=false"}}){
            runner(null).withBean(com.Hotel.Module_BaoTri.service.MaintenanceService.class,()->service)
                .withBean(com.Hotel.Module_BaoTri.repository.MaintenanceRepository.class,()->repository)
                .withUserConfiguration(com.Hotel.Module_BaoTri.service.MaintenanceLifecycleJob.class).withPropertyValues(settings)
                .run(context->assertEquals(settings.length==2,context.containsBean("maintenanceLifecycleJob")));
        }
        org.mockito.Mockito.verifyNoInteractions(service,repository);
    }
}
