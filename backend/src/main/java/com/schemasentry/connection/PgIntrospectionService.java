package com.schemasentry.connection;

import com.schemasentry.common.AppProperties;
import com.schemasentry.common.CryptoService;
import com.schemasentry.common.HostSafetyValidator;
import org.springframework.stereotype.Service;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

@Service
public class PgIntrospectionService {

    private final CryptoService cryptoService;
    private final HostSafetyValidator hostSafetyValidator;
    private final AppProperties properties;

    public PgIntrospectionService(CryptoService cryptoService,
                                  HostSafetyValidator hostSafetyValidator,
                                  AppProperties properties) {
        this.cryptoService = cryptoService;
        this.hostSafetyValidator = hostSafetyValidator;
        this.properties = properties;
    }

    public ConnectionDtos.ConnectionTestResult testConnection(DatabaseConnectionEntity conn) {
        hostSafetyValidator.validateHost(conn.getHost());
        List<String> warnings = new ArrayList<>();
        try (Connection jdbc = openReadOnlyConnection(conn)) {
            String pgVersion = "";
            try (PreparedStatement ps = jdbc.prepareStatement("SELECT version()");
                 ResultSet rs = ps.executeQuery()) {
                ps.setQueryTimeout(properties.limits().dbQueryTimeoutSeconds());
                if (rs.next()) {
                    pgVersion = rs.getString(1);
                }
            }

            boolean isSuperOrCreator = false;
            try (PreparedStatement ps = jdbc.prepareStatement("""
                    SELECT rolsuper, rolcreatedb, rolcreaterole
                    FROM pg_roles WHERE rolname = current_user
                    """)) {
                ps.setQueryTimeout(properties.limits().dbQueryTimeoutSeconds());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        if (rs.getBoolean("rolsuper")) {
                            isSuperOrCreator = true;
                            warnings.add("Connected role has SUPERUSER privileges. Use a dedicated read-only role.");
                        }
                        if (rs.getBoolean("rolcreatedb") || rs.getBoolean("rolcreaterole")) {
                            isSuperOrCreator = true;
                            warnings.add("Connected role can create databases or roles. Prefer least-privilege read-only access.");
                        }
                    }
                }
            }

            boolean hasTableWritePriv = false;
            try (PreparedStatement ps = jdbc.prepareStatement("""
                    SELECT EXISTS (
                        SELECT 1 FROM information_schema.table_privileges
                        WHERE grantee = current_user
                          AND table_schema NOT IN ('pg_catalog', 'information_schema')
                          AND privilege_type IN ('INSERT', 'UPDATE', 'DELETE', 'TRUNCATE')
                    )
                    """)) {
                ps.setQueryTimeout(properties.limits().dbQueryTimeoutSeconds());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getBoolean(1)) {
                        hasTableWritePriv = true;
                        warnings.add("Connected role has write privileges on user tables. SchemaSentry recommends read-only introspection.");
                    }
                }
            }

            boolean readOnlyVerified = !isSuperOrCreator && !hasTableWritePriv;
            if ("disable".equals(conn.getSslMode()) && !"DEV".equals(conn.getEnvironment())) {
                warnings.add("SSL is disabled for a non-DEV connection. Consider setting ssl_mode to require or verify-full.");
            }
            return new ConnectionDtos.ConnectionTestResult(
                    true, readOnlyVerified, pgVersion, "Connection succeeded.", warnings, Instant.now()
            );
        } catch (SQLException e) {
            return new ConnectionDtos.ConnectionTestResult(
                    false, false, null, sanitizeSqlError(e), warnings, Instant.now()
            );
        }
    }

    public Map<String, Object> introspectSchema(DatabaseConnectionEntity conn) {
        hostSafetyValidator.validateHost(conn.getHost());
        int timeout = properties.limits().dbQueryTimeoutSeconds();
        try (Connection jdbc = openReadOnlyConnection(conn)) {
            Map<String, Map<String, Object>> tables = new LinkedHashMap<>();

            // 1. Tables + approximate row counts & total relation size (zero row data read)
            try (PreparedStatement ps = jdbc.prepareStatement("""
                    SELECT n.nspname AS schema_name,
                           c.relname AS table_name,
                           GREATEST(c.reltuples::bigint, 0) AS approx_rows,
                           pg_total_relation_size(c.oid) AS total_bytes
                    FROM pg_class c
                    JOIN pg_namespace n ON n.oid = c.relnamespace
                    WHERE c.relkind IN ('r', 'p')
                      AND n.nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast')
                    ORDER BY n.nspname, c.relname
                    """)) {
                ps.setQueryTimeout(timeout);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String schema = rs.getString("schema_name");
                        String table = rs.getString("table_name");
                        String key = schema + "." + table;
                        Map<String, Object> t = new LinkedHashMap<>();
                        t.put("schema", schema);
                        t.put("name", table);
                        t.put("approxRows", rs.getLong("approx_rows"));
                        t.put("totalBytes", rs.getLong("total_bytes"));
                        t.put("columns", new ArrayList<Map<String, Object>>());
                        t.put("constraints", new ArrayList<Map<String, Object>>());
                        t.put("indexes", new ArrayList<Map<String, Object>>());
                        t.put("triggers", new ArrayList<Map<String, Object>>());
                        tables.put(key, t);
                    }
                }
            }

            // 2. Columns
            try (PreparedStatement ps = jdbc.prepareStatement("""
                    SELECT n.nspname AS schema_name,
                           c.relname AS table_name,
                           a.attname AS column_name,
                           pg_catalog.format_type(a.atttypid, a.atttypmod) AS data_type,
                           NOT a.attnotnull AS is_nullable,
                           pg_get_expr(d.adbin, d.adrelid) AS column_default,
                           a.attnum AS ordinal
                    FROM pg_attribute a
                    JOIN pg_class c ON c.oid = a.attrelid
                    JOIN pg_namespace n ON n.oid = c.relnamespace
                    LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
                    WHERE c.relkind IN ('r', 'p')
                      AND n.nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast')
                      AND a.attnum > 0
                      AND NOT a.attisdropped
                    ORDER BY n.nspname, c.relname, a.attnum
                    """)) {
                ps.setQueryTimeout(timeout);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> t = tables.get(rs.getString("schema_name") + "." + rs.getString("table_name"));
                        if (t == null) continue;
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> cols = (List<Map<String, Object>>) t.get("columns");
                        Map<String, Object> col = new LinkedHashMap<>();
                        col.put("name", rs.getString("column_name"));
                        col.put("dataType", rs.getString("data_type"));
                        col.put("nullable", rs.getBoolean("is_nullable"));
                        col.put("defaultValue", rs.getString("column_default"));
                        col.put("ordinal", rs.getInt("ordinal"));
                        cols.add(col);
                    }
                }
            }

            // 3. Constraints (PK, UNIQUE, CHECK, FOREIGN KEY)
            List<Map<String, Object>> foreignKeys = new ArrayList<>();
            try (PreparedStatement ps = jdbc.prepareStatement("""
                    SELECT n.nspname AS schema_name,
                           c.relname AS table_name,
                           con.conname AS constraint_name,
                           con.contype AS constraint_type,
                           pg_get_constraintdef(con.oid) AS definition,
                           rn.nspname AS ref_schema,
                           rc.relname AS ref_table,
                           ARRAY(SELECT a.attname FROM unnest(con.conkey) WITH ORDINALITY k(attnum, ord)
                                 JOIN pg_attribute a ON a.attrelid = con.conrelid AND a.attnum = k.attnum
                                 ORDER BY k.ord) AS local_cols,
                           ARRAY(SELECT a.attname FROM unnest(con.confkey) WITH ORDINALITY k(attnum, ord)
                                 JOIN pg_attribute a ON a.attrelid = con.confrelid AND a.attnum = k.attnum
                                 ORDER BY k.ord) AS ref_cols
                    FROM pg_constraint con
                    JOIN pg_class c ON c.oid = con.conrelid
                    JOIN pg_namespace n ON n.oid = c.relnamespace
                    LEFT JOIN pg_class rc ON rc.oid = con.confrelid
                    LEFT JOIN pg_namespace rn ON rn.oid = rc.relnamespace
                    WHERE n.nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast')
                    ORDER BY n.nspname, c.relname, con.conname
                    """)) {
                ps.setQueryTimeout(timeout);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String schema = rs.getString("schema_name");
                        String table = rs.getString("table_name");
                        Map<String, Object> t = tables.get(schema + "." + table);
                        if (t == null) continue;
                        String rawType = rs.getString("constraint_type");
                        String type = switch (rawType) {
                            case "p" -> "PRIMARY_KEY";
                            case "f" -> "FOREIGN_KEY";
                            case "u" -> "UNIQUE";
                            case "c" -> "CHECK";
                            default -> rawType;
                        };
                        List<String> localCols = toStringList(rs.getArray("local_cols"));
                        List<String> refCols = toStringList(rs.getArray("ref_cols"));
                        Map<String, Object> con = new LinkedHashMap<>();
                        con.put("name", rs.getString("constraint_name"));
                        con.put("type", type);
                        con.put("definition", rs.getString("definition"));
                        con.put("columns", localCols);
                        if ("FOREIGN_KEY".equals(type)) {
                            con.put("referencedSchema", rs.getString("ref_schema"));
                            con.put("referencedTable", rs.getString("ref_table"));
                            con.put("referencedColumns", refCols);
                            Map<String, Object> fk = new LinkedHashMap<>(con);
                            fk.put("sourceSchema", schema);
                            fk.put("sourceTable", table);
                            foreignKeys.add(fk);
                        }
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> cons = (List<Map<String, Object>>) t.get("constraints");
                        cons.add(con);
                    }
                }
            }

            // 4. Indexes
            try (PreparedStatement ps = jdbc.prepareStatement("""
                    SELECT n.nspname AS schema_name,
                           t.relname AS table_name,
                           i.relname AS index_name,
                           ix.indisunique AS is_unique,
                           ix.indisprimary AS is_primary,
                           pg_get_indexdef(ix.indexrelid) AS definition,
                           ARRAY(SELECT a.attname FROM unnest(ix.indkey) WITH ORDINALITY k(attnum, ord)
                                 JOIN pg_attribute a ON a.attrelid = ix.indrelid AND a.attnum = k.attnum
                                 WHERE k.attnum > 0
                                 ORDER BY k.ord) AS columns
                    FROM pg_index ix
                    JOIN pg_class t ON t.oid = ix.indrelid
                    JOIN pg_class i ON i.oid = ix.indexrelid
                    JOIN pg_namespace n ON n.oid = t.relnamespace
                    WHERE n.nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast')
                    ORDER BY n.nspname, t.relname, i.relname
                    """)) {
                ps.setQueryTimeout(timeout);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> t = tables.get(rs.getString("schema_name") + "." + rs.getString("table_name"));
                        if (t == null) continue;
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> idxs = (List<Map<String, Object>>) t.get("indexes");
                        Map<String, Object> idx = new LinkedHashMap<>();
                        idx.put("name", rs.getString("index_name"));
                        idx.put("unique", rs.getBoolean("is_unique"));
                        idx.put("primary", rs.getBoolean("is_primary"));
                        idx.put("definition", rs.getString("definition"));
                        idx.put("columns", toStringList(rs.getArray("columns")));
                        idxs.add(idx);
                    }
                }
            }

            // 5. Views & dependencies
            List<Map<String, Object>> views = new ArrayList<>();
            try (PreparedStatement ps = jdbc.prepareStatement("""
                    SELECT n.nspname AS schema_name,
                           c.relname AS view_name,
                           COALESCE(ARRAY(
                               SELECT DISTINCT dep_n.nspname || '.' || dep_c.relname
                               FROM pg_rewrite r
                               JOIN pg_depend d ON d.objid = r.oid
                               JOIN pg_class dep_c ON dep_c.oid = d.refobjid
                               JOIN pg_namespace dep_n ON dep_n.oid = dep_c.relnamespace
                               WHERE r.ev_class = c.oid
                                 AND dep_c.oid <> c.oid
                                 AND dep_c.relkind IN ('r', 'p', 'v', 'm')
                           ), ARRAY[]::text[]) AS depends_on
                    FROM pg_class c
                    JOIN pg_namespace n ON n.oid = c.relnamespace
                    WHERE c.relkind IN ('v', 'm')
                      AND n.nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast')
                    ORDER BY n.nspname, c.relname
                    """)) {
                ps.setQueryTimeout(timeout);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> v = new LinkedHashMap<>();
                        v.put("schema", rs.getString("schema_name"));
                        v.put("name", rs.getString("view_name"));
                        v.put("dependsOn", toStringList(rs.getArray("depends_on")));
                        views.add(v);
                    }
                }
            }

            // 6. Triggers
            try (PreparedStatement ps = jdbc.prepareStatement("""
                    SELECT n.nspname AS schema_name,
                           c.relname AS table_name,
                           tg.tgname AS trigger_name,
                           pg_get_triggerdef(tg.oid) AS definition
                    FROM pg_trigger tg
                    JOIN pg_class c ON c.oid = tg.tgrelid
                    JOIN pg_namespace n ON n.oid = c.relnamespace
                    WHERE NOT tg.tgisinternal
                      AND n.nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast')
                    ORDER BY n.nspname, c.relname, tg.tgname
                    """)) {
                ps.setQueryTimeout(timeout);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> t = tables.get(rs.getString("schema_name") + "." + rs.getString("table_name"));
                        if (t == null) continue;
                        @SuppressWarnings("unchecked")
                        List<Map<String, Object>> trgs = (List<Map<String, Object>>) t.get("triggers");
                        Map<String, Object> trg = new LinkedHashMap<>();
                        trg.put("name", rs.getString("trigger_name"));
                        trg.put("definition", rs.getString("definition"));
                        trgs.add(trg);
                    }
                }
            }

            Map<String, Object> schema = new LinkedHashMap<>();
            schema.put("capturedAt", Instant.now().toString());
            schema.put("tables", new ArrayList<>(tables.values()));
            schema.put("foreignKeys", foreignKeys);
            schema.put("views", views);
            return schema;
        } catch (SQLException e) {
            throw new IllegalStateException("Schema introspection failed: " + sanitizeSqlError(e));
        }
    }

    private Connection openReadOnlyConnection(DatabaseConnectionEntity conn) throws SQLException {
        String password = cryptoService.decrypt(conn.getEncryptedPassword());
        String url = "jdbc:postgresql://" + conn.getHost() + ":" + conn.getPort() + "/" + conn.getDatabaseName();
        Properties props = new Properties();
        props.setProperty("user", conn.getUsername());
        props.setProperty("password", password);
        props.setProperty("sslmode", conn.getSslMode());
        props.setProperty("connectTimeout", String.valueOf(properties.limits().dbConnectTimeoutSeconds()));
        props.setProperty("socketTimeout", String.valueOf(properties.limits().dbQueryTimeoutSeconds()));
        props.setProperty("options", "-c default_transaction_read_only=on -c statement_timeout="
                + (properties.limits().dbQueryTimeoutSeconds() * 1000));
        props.setProperty("ApplicationName", "SchemaSentry-Introspector");
        DriverManager.setLoginTimeout(properties.limits().dbConnectTimeoutSeconds());
        Connection jdbc = DriverManager.getConnection(url, props);
        jdbc.setReadOnly(true);
        return jdbc;
    }

    private List<String> toStringList(java.sql.Array sqlArray) throws SQLException {
        if (sqlArray == null) return List.of();
        Object raw = sqlArray.getArray();
        if (raw instanceof Object[] arr) {
            List<String> out = new ArrayList<>(arr.length);
            for (Object o : arr) {
                if (o != null) out.add(o.toString());
            }
            return out;
        }
        return List.of();
    }

    private String sanitizeSqlError(SQLException e) {
        String msg = e.getMessage();
        if (msg == null || msg.isBlank()) {
            return "Database connection error (SQLState " + e.getSQLState() + ").";
        }
        // Keep message concise and never accidentally include multi-line driver traces
        String singleLine = msg.replace('\n', ' ').replace('\r', ' ').trim();
        return singleLine.length() > 260 ? singleLine.substring(0, 260) : singleLine;
    }
}
