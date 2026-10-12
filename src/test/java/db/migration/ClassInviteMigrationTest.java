package db.migration;

import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.Test;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class ClassInviteMigrationTest {
  @Test void acceptsColumnAlreadyAddedByAdminPlatform() throws Exception {
    try(var connection=DriverManager.getConnection("jdbc:h2:mem:existing_invite;MODE=MySQL;DATABASE_TO_LOWER=TRUE","sa","")) {
      try(var statement=connection.createStatement()) {
        statement.execute("CREATE TABLE classes(id BIGINT PRIMARY KEY,invite_code VARCHAR(6))");
        statement.execute("INSERT INTO classes(id,invite_code) VALUES(1,'001234')");
      }
      Context context=mock(Context.class);
      when(context.getConnection()).thenReturn(connection);
      new V5__class_invite_visibility().migrate(context);
      try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT invite_code FROM classes WHERE id=1")) {
        rows.next();assertEquals("001234",rows.getString(1));
      }
    }
  }
}
