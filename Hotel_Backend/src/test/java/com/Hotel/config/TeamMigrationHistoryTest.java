package com.Hotel.config;

import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TeamMigrationHistoryTest {
    @Test void keepsOriginalTeamMigrationNamesAndBodiesUnchanged() throws Exception {
        var expected=new Properties();
        try(var input=getClass().getResourceAsStream("/team-migrations-83023ec.properties")){
            assertNotNull(input); expected.load(input);
        }
        assertEquals(32,expected.size());
        for(String name:expected.stringPropertyNames()){
            var file=Path.of("src/main/resources/db/migration",name);
            assertTrue(Files.isRegularFile(file),"Missing original team migration: "+name);
            assertEquals(expected.getProperty(name),HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(Files.readString(file).replace("\r\n","\n").getBytes(StandardCharsets.UTF_8))),name);
        }
        assertTrue(Files.isRegularFile(Path.of("src/main/resources/db/migration/V40__amenity_booking_history.sql")));
        assertTrue(Files.isRegularFile(Path.of("src/main/resources/db/migration/V41__role_registration_requests.sql")));
    }
}
