package lending.shared.jdbc;

import java.sql.Connection;
import java.sql.SQLException;

@FunctionalInterface
public interface SqlFunction<T> {

    T apply(Connection dbConnection) throws SQLException;
}
