import java.sql.DriverManager;
public class EnsureLocalDatabase {
    public static void main(String[] args) throws Exception {
        String database = args.length == 0 ? "su_hotel_local" : args[0];
        if (!database.matches("su_hotel_[a-z0-9_]+")) throw new IllegalArgumentException("Invalid local database name");
        try (var connection = DriverManager.getConnection(
                "jdbc:postgresql://127.0.0.1:5433/postgres", "hotel_admin", System.getenv("PGPASSWORD"))) {
            boolean exists;
            try (var statement = connection.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
                statement.setString(1, database);
                try (var result = statement.executeQuery()) { exists = result.next(); }
            }
            if (!exists) {
                try (var statement = connection.createStatement()) { statement.execute("CREATE DATABASE " + database); }
            }
        }
        System.out.println("Local database " + database + " is ready.");
    }
}
