import java.sql.DriverManager;
public class EnsureLocalDatabase {
    public static void main(String[] args) throws Exception {
        try (var connection = DriverManager.getConnection(
                "jdbc:postgresql://127.0.0.1:5433/postgres", "hotel_admin", System.getenv("PGPASSWORD"))) {
            boolean exists;
            try (var statement = connection.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
                statement.setString(1, "su_hotel_local");
                try (var result = statement.executeQuery()) { exists = result.next(); }
            }
            if (!exists) {
                try (var statement = connection.createStatement()) { statement.execute("CREATE DATABASE su_hotel_local"); }
            }
        }
        System.out.println("Local database su_hotel_local is ready.");
    }
}
