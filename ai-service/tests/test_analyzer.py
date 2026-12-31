import pytest

from app.analyzer.engine import revalidate_recommendation, run_deterministic_analysis
from app.analyzer.parser import format_sql
from app.analyzer.scorer import apply_ai_adjustment
from app.core.config import load_settings
from app.models.schemas import AppCodeSnippet, SaferRecommendation


def _settings():
    return load_settings()


SAMPLE_SNAPSHOT = {
    "tables": [
        {
            "schema": "public",
            "name": "customers",
            "approxRows": 1_500_000,
            "totalBytes": 250_000_000,
            "columns": [
                {"name": "id", "dataType": "bigint", "nullable": False},
                {"name": "email", "dataType": "character varying(255)", "nullable": False},
                {"name": "tier", "dataType": "character varying(32)", "nullable": False},
            ],
            "indexes": [{"name": "customers_pkey", "columns": ["id"], "unique": True, "primary": True}],
            "triggers": [{"name": "trg_customers_audit", "definition": "..."}],
        },
        {
            "schema": "public",
            "name": "orders",
            "approxRows": 50_000,
            "totalBytes": 12_000_000,
            "columns": [
                {"name": "id", "dataType": "bigint", "nullable": False},
                {"name": "customer_id", "dataType": "bigint", "nullable": False},
                {"name": "status", "dataType": "character varying(32)", "nullable": False},
            ],
            "indexes": [{"name": "idx_orders_customer_id", "columns": ["customer_id"], "unique": False, "primary": False}],
            "triggers": [],
        },
    ],
    "foreignKeys": [
        {
            "name": "orders_customer_id_fkey",
            "sourceSchema": "public",
            "sourceTable": "orders",
            "referencedSchema": "public",
            "referencedTable": "customers",
            "columns": ["customer_id"],
            "referencedColumns": ["id"],
        }
    ],
    "views": [
        {"schema": "public", "name": "active_orders", "dependsOn": ["public.orders", "public.customers"]}
    ],
}


def _codes(res) -> set[str]:
    return {f.ruleCode for f in res.findings}


def test_drop_table_critical_with_blast_radius():
    res = run_deterministic_analysis("DROP TABLE customers;", SAMPLE_SNAPSHOT, [], _settings())
    assert res.valid is True
    assert res.severity == "CRITICAL"
    assert res.deterministicScore >= 75
    assert res.hasCriticalDestructive is True
    codes = _codes(res)
    assert {"DROP_TABLE", "LARGE_TABLE_IMPACT", "DEPENDENT_VIEWS_IMPACTED", "INBOUND_FK_DEPENDENCY"} <= codes
    assert "public.active_orders" in res.schemaImpact.impactedViews
    assert "public.orders" in res.schemaImpact.dependentTables


def test_drop_table_cascade():
    res = run_deterministic_analysis("DROP TABLE public.customers CASCADE;", SAMPLE_SNAPSHOT, [], _settings())
    assert "DROP_TABLE" in _codes(res)
    assert "DESTRUCTIVE_CASCADE" in _codes(res)
    assert res.severity == "CRITICAL"


def test_truncate_cascade_critical():
    res = run_deterministic_analysis("TRUNCATE TABLE orders CASCADE;", SAMPLE_SNAPSHOT, [], _settings())
    assert {"TRUNCATE_TABLE", "DESTRUCTIVE_CASCADE"} <= _codes(res)
    assert res.severity == "CRITICAL"


def test_delete_without_where_is_critical():
    res = run_deterministic_analysis("DELETE FROM orders;", None, [], _settings())
    assert "DELETE_WITHOUT_WHERE" in _codes(res)
    assert res.severity == "CRITICAL"


def test_delete_with_where_is_not_critical():
    res = run_deterministic_analysis("DELETE FROM orders WHERE status = 'expired';", None, [], _settings())
    assert "DELETE_WITHOUT_WHERE" not in _codes(res)
    assert "DATA_DELETE_DML" in _codes(res)
    assert res.severity == "LOW"


def test_update_without_where_is_critical():
    res = run_deterministic_analysis("UPDATE orders SET status = 'archived';", None, [], _settings())
    assert "UPDATE_WITHOUT_WHERE" in _codes(res)
    assert res.severity == "CRITICAL"


def test_drop_column_with_app_code_match():
    snippet = AppCodeSnippet(
        filename="OrderService.java",
        language="java",
        content="String sql = \"SELECT id, status FROM orders WHERE id = ?\";\n",
    )
    res = run_deterministic_analysis(
        "ALTER TABLE orders DROP COLUMN status;",
        SAMPLE_SNAPSHOT,
        [snippet],
        _settings(),
    )
    codes = _codes(res)
    assert "DROP_COLUMN" in codes
    assert "APP_CODE_REFERENCE_MATCH" in codes
    assert len(res.appCompatibility.matches) == 1
    assert res.appCompatibility.matches[0].lineNumber == 1
    assert res.appCompatibility.matches[0].symbol == "status"


def test_alter_column_type_triggers_rewrite_flag():
    res = run_deterministic_analysis(
        "ALTER TABLE customers ALTER COLUMN tier TYPE integer USING tier::integer;",
        SAMPLE_SNAPSHOT,
        [],
        _settings(),
    )
    assert "ALTER_COLUMN_TYPE_REWRITE" in _codes(res)
    assert res.lockAnalysis.hasTableRewrite is True
    assert res.lockAnalysis.highestLockLevel == "ACCESS EXCLUSIVE"


def test_set_not_null_blocking():
    res = run_deterministic_analysis("ALTER TABLE orders ALTER COLUMN status SET NOT NULL;", None, [], _settings())
    assert "SET_NOT_NULL_BLOCKING" in _codes(res)


def test_add_column_not_null_without_default():
    res = run_deterministic_analysis("ALTER TABLE orders ADD COLUMN region TEXT NOT NULL;", None, [], _settings())
    assert "ADD_COLUMN_NOT_NULL_NO_DEFAULT" in _codes(res)


def test_add_column_volatile_default():
    res = run_deterministic_analysis(
        "ALTER TABLE orders ADD COLUMN trace_id UUID DEFAULT gen_random_uuid();",
        None,
        [],
        _settings(),
    )
    assert "ADD_COLUMN_VOLATILE_DEFAULT" in _codes(res)
    assert res.lockAnalysis.hasTableRewrite is True


def test_add_column_nullable_constant_is_low_risk():
    res = run_deterministic_analysis(
        "SET lock_timeout = '3s';\nALTER TABLE orders ADD COLUMN notes TEXT;",
        None,
        [],
        _settings(),
    )
    assert res.valid is True
    assert res.severity == "LOW"
    assert res.lockAnalysis.hasLockTimeout is True


def test_create_index_non_concurrent_vs_concurrent():
    non_conc = run_deterministic_analysis("CREATE INDEX idx_orders_status ON orders(status);", None, [], _settings())
    assert "CREATE_INDEX_NOT_CONCURRENT" in _codes(non_conc)

    conc = run_deterministic_analysis(
        "CREATE INDEX CONCURRENTLY idx_orders_status ON orders(status);", None, [], _settings()
    )
    assert "CREATE_INDEX_NOT_CONCURRENT" not in _codes(conc)
    assert conc.lockAnalysis.hasNonTransactionalDdl is True
    assert "NON_TRANSACTIONAL_DDL_MIX" not in _codes(conc)


def test_non_transactional_ddl_mixed_with_other_stmt():
    sql = """
    BEGIN;
    CREATE INDEX CONCURRENTLY idx_orders_status ON orders(status);
    COMMIT;
    """
    res = run_deterministic_analysis(sql, None, [], _settings())
    assert "NON_TRANSACTIONAL_DDL_MIX" in _codes(res)


def test_drop_index_non_concurrent():
    res = run_deterministic_analysis("DROP INDEX idx_orders_status;", None, [], _settings())
    assert "DROP_INDEX_NOT_CONCURRENT" in _codes(res)


def test_add_fk_and_check_without_not_valid():
    sql = """
    ALTER TABLE orders ADD CONSTRAINT fk_c FOREIGN KEY (customer_id) REFERENCES customers(id);
    ALTER TABLE orders ADD CONSTRAINT chk_s CHECK (status <> '');
    """
    res = run_deterministic_analysis(sql, SAMPLE_SNAPSHOT, [], _settings())
    codes = _codes(res)
    assert "ADD_CONSTRAINT_IMMEDIATE_VALIDATE" in codes
    # Existing snapshot already indexes orders.customer_id, so false positive should be removed
    assert "UNINDEXED_FOREIGN_KEY" not in codes


def test_add_check_not_valid_suppresses_immediate_validate():
    sql = "SET lock_timeout = '2s';\nALTER TABLE orders ADD CONSTRAINT chk_s CHECK (status <> '') NOT VALID;"
    res = run_deterministic_analysis(sql, None, [], _settings())
    assert "ADD_CONSTRAINT_IMMEDIATE_VALIDATE" not in _codes(res)


def test_rename_column():
    res = run_deterministic_analysis("ALTER TABLE orders RENAME COLUMN status TO order_status;", None, [], _settings())
    assert "RENAME_TABLE_OR_COLUMN" in _codes(res)


def test_alter_enum_value():
    res = run_deterministic_analysis("ALTER TYPE order_status ADD VALUE 'refunded';", None, [], _settings())
    assert "ALTER_ENUM_VALUE" in _codes(res)
    assert res.lockAnalysis.hasNonTransactionalDdl is True


def test_do_block_flagged_manual_review():
    res = run_deterministic_analysis("DO $$ BEGIN PERFORM 1; END $$;", None, [], _settings())
    assert "UNPARSEABLE_DYNAMIC_SQL" in _codes(res)


def test_invalid_sql_returns_syntax_error():
    res = run_deterministic_analysis("ALTER TABEL orders DRP COLUMN foo;", None, [], _settings())
    assert res.valid is False
    assert res.syntaxError is not None
    assert "SYNTAX_ERROR" in _codes(res)


def test_unsafe_ordering_dml_plus_drop_column():
    sql = "UPDATE orders SET status = 'done' WHERE status = 'pending';\nALTER TABLE orders DROP COLUMN status;"
    res = run_deterministic_analysis(sql, None, [], _settings())
    assert "UNSAFE_MIGRATION_ORDERING" in _codes(res)


def test_ai_adjustment_cannot_downgrade_critical_destructive():
    adj, final_score, sev = apply_ai_adjustment(80, -15, True, _settings())
    assert final_score >= 75
    assert sev == "CRITICAL"
    assert adj == 0 or final_score == 75 or final_score == 80


def test_recommendation_revalidation_catches_bad_and_verifies_good():
    bad = SaferRecommendation(
        title="Bad SQL",
        rationale="Broken",
        strategy="OTHER",
        recommendedSql="CREAT INDEX idx_x ON orders(status);",
    )
    checked_bad = revalidate_recommendation(bad, 23, None, [], _settings())
    assert checked_bad.revalidationPassed is False
    assert "Invalid PostgreSQL syntax" in checked_bad.revalidationMessage

    good = SaferRecommendation(
        title="Use CONCURRENTLY",
        rationale="Avoids write lock",
        strategy="CONCURRENT_INDEX",
        recommendedSql="CREATE INDEX CONCURRENTLY idx_orders_status ON orders(status);",
    )
    checked_good = revalidate_recommendation(good, 23, None, [], _settings())
    assert checked_good.revalidationPassed is True
    assert checked_good.reanalysisScore == 0


def test_format_sql_uses_pglast():
    formatted = format_sql("select id,status from orders where status='pending';")
    assert "SELECT" in formatted.upper()
    assert "orders" in formatted
