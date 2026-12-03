import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;

/** Explicit sample inventory setup for the isolated local-development database. */
public class SeedLocalInventory {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Pass Hotel_Database/sql/03_seed.sql");
        String seed = Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
        int inventoryEnd = seed.indexOf("INSERT INTO customers");
        if (inventoryEnd < 0) throw new IllegalStateException("Inventory section was not found in the seed script");
        try (var connection = DriverManager.getConnection(
                "jdbc:postgresql://127.0.0.1:5433/su_hotel_local", "hotel_admin", System.getenv("PGPASSWORD"))) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("SELECT pg_advisory_xact_lock(hashtext('hrs-local-sample-inventory'))");
                long branches, types, rooms;
                try (var result = statement.executeQuery("""
                        SELECT (SELECT count(*) FROM hotel.branches),
                               (SELECT count(*) FROM hotel.room_types),
                               (SELECT count(*) FROM hotel.rooms)
                        """)) {
                    result.next();
                    branches = result.getLong(1);
                    types = result.getLong(2);
                    rooms = result.getLong(3);
                }
                if (rooms > 0) {
                    connection.rollback();
                    System.out.println("Local inventory already exists (" + rooms + " rooms). No changes made.");
                    return;
                }
                if (branches > 0 || types > 0) {
                    throw new IllegalStateException("Partial inventory exists. Inspect it before adding sample data.");
                }
                // Reuse only roles, branches, room types and rooms from the repository seed.
                // Customers, services, promotions and existing accounts are outside this operation.
                statement.execute(seed.substring(0, inventoryEnd));
                try (var result = statement.executeQuery("""
                        SELECT (SELECT count(*) FROM hotel.branches),
                               (SELECT count(*) FROM hotel.room_types),
                               (SELECT count(*) FROM hotel.rooms)
                        """)) {
                    result.next();
                    System.out.printf("Sample inventory ready: %d branches, %d room types, %d rooms.%n",
                            result.getLong(1), result.getLong(2), result.getLong(3));
                }
                connection.commit();
            } catch (Exception failure) {
                connection.rollback();
                throw failure;
            }
        }
    }
}
