package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

/** The admin platform may have added this shared column before the cloud service upgrades. */
public class V5__class_invite_visibility extends BaseJavaMigration {
  @Override public void migrate(Context context) throws Exception {
    Connection connection=context.getConnection();
    try(ResultSet columns=connection.getMetaData().getColumns(connection.getCatalog(),null,"classes","invite_code")) {
      if(columns.next())return;
    }
    try(Statement statement=connection.createStatement()) {
      statement.execute("ALTER TABLE classes ADD COLUMN invite_code VARCHAR(6)");
    }
  }
}
