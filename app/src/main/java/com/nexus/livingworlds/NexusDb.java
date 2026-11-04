package com.nexus.livingworlds;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/** Единственный источник истины для структурированных данных. Миграции — по номеру версии. */
public class NexusDb extends SQLiteOpenHelper {
    public static final int VERSION = 7;

    public NexusDb(Context c) {
        this(c, "nexus.db");
    }

    public NexusDb(Context c, String name) {
        super(c, name, null, VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        migrate(db, 0);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        migrate(db, oldVersion);
    }

    /** Вызывается внутри транзакции SQLiteOpenHelper: при ошибке версия не меняется. */
    private void migrate(SQLiteDatabase db, int from) {
        if (from < 1) {
            db.execSQL("CREATE TABLE worlds (" +
                    "id TEXT PRIMARY KEY, name TEXT NOT NULL, description TEXT NOT NULL DEFAULT ''," +
                    "kind TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE characters (" +
                    "id TEXT PRIMARY KEY, world_id TEXT NOT NULL REFERENCES worlds(id) ON DELETE CASCADE," +
                    "name TEXT NOT NULL, role TEXT NOT NULL DEFAULT '', age TEXT NOT NULL DEFAULT ''," +
                    "description TEXT NOT NULL DEFAULT '', goal TEXT NOT NULL DEFAULT ''," +
                    "created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)");
            db.execSQL("CREATE INDEX idx_characters_world ON characters(world_id)");
            db.execSQL("CREATE TABLE events (" +
                    "id TEXT PRIMARY KEY, world_id TEXT NOT NULL REFERENCES worlds(id) ON DELETE CASCADE," +
                    "kind TEXT NOT NULL, text TEXT NOT NULL, created_at INTEGER NOT NULL)");
            db.execSQL("CREATE INDEX idx_events_world_time ON events(world_id, created_at)");
            db.execSQL("CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
        }
        if (from < 2) {
            for (String col : new String[]{"gender", "species", "appearance", "motivation", "habits", "schedule", "restrictions"}) {
                db.execSQL("ALTER TABLE characters ADD COLUMN " + col + " TEXT NOT NULL DEFAULT ''");
            }
            db.execSQL("CREATE TABLE character_traits (" +
                    "character_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE," +
                    "trait_id TEXT NOT NULL, intensity INTEGER NOT NULL CHECK(intensity BETWEEN 0 AND 100)," +
                    "PRIMARY KEY(character_id, trait_id))");
            db.execSQL("CREATE TABLE character_archetypes (" +
                    "character_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE," +
                    "archetype_id TEXT NOT NULL, intensity INTEGER NOT NULL CHECK(intensity BETWEEN 0 AND 100)," +
                    "PRIMARY KEY(character_id, archetype_id))");
            db.execSQL("CREATE TABLE character_goals (" +
                    "id TEXT PRIMARY KEY, character_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE," +
                    "text TEXT NOT NULL, priority INTEGER NOT NULL DEFAULT 2, status TEXT NOT NULL DEFAULT 'active'," +
                    "created_at INTEGER NOT NULL)");
            db.execSQL("CREATE INDEX idx_goals_character ON character_goals(character_id)");
            db.execSQL("CREATE TABLE custom_traits (" +
                    "id TEXT PRIMARY KEY, name TEXT NOT NULL, category TEXT NOT NULL DEFAULT ''," +
                    "description TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE custom_archetypes (" +
                    "id TEXT PRIMARY KEY, name TEXT NOT NULL, description TEXT NOT NULL DEFAULT ''," +
                    "created_at INTEGER NOT NULL)");
            // Старое поле characters.goal переносим в список целей и больше не используем (один источник истины).
            db.execSQL("INSERT INTO character_goals(id,character_id,text,priority,status,created_at) " +
                    "SELECT lower(hex(randomblob(16))), id, goal, 2, 'active', updated_at FROM characters WHERE goal<>''");
        }
        if (from < 3) {
            db.execSQL("CREATE TABLE character_state (" +
                    "character_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE," +
                    "kind TEXT NOT NULL CHECK(kind IN ('need','emotion')), key TEXT NOT NULL," +
                    "value INTEGER NOT NULL CHECK(value BETWEEN 0 AND 100), PRIMARY KEY(character_id, kind, key))");
            db.execSQL("CREATE TABLE relationships (" +
                    "from_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE," +
                    "to_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE," +
                    "param TEXT NOT NULL, value INTEGER NOT NULL CHECK(value BETWEEN 0 AND 100)," +
                    "PRIMARY KEY(from_id, to_id, param), CHECK(from_id <> to_id))");
            db.execSQL("CREATE TABLE world_rules (" +
                    "id TEXT PRIMARY KEY, world_id TEXT NOT NULL REFERENCES worlds(id) ON DELETE CASCADE," +
                    "category TEXT NOT NULL, text TEXT NOT NULL, created_at INTEGER NOT NULL)");
            db.execSQL("CREATE INDEX idx_rules_world ON world_rules(world_id)");
        }
        if (from < 4) { // ИИ-подключения, секреты (шифрованные), журнал запросов, маршрутизация задач
            db.execSQL("CREATE TABLE api_connections (" +
                    "id TEXT PRIMARY KEY, name TEXT NOT NULL, provider TEXT NOT NULL DEFAULT 'custom', format TEXT NOT NULL," +
                    "base_url TEXT NOT NULL, auth_type TEXT NOT NULL DEFAULT 'bearer', auth_header TEXT NOT NULL DEFAULT ''," +
                    "extra_headers TEXT NOT NULL DEFAULT '{}', model TEXT NOT NULL DEFAULT '', timeout_ms INTEGER NOT NULL DEFAULT 60000," +
                    "price_in REAL NOT NULL DEFAULT 0, price_out REAL NOT NULL DEFAULT 0, enabled INTEGER NOT NULL DEFAULT 1," +
                    "last_status TEXT NOT NULL DEFAULT '', last_error TEXT NOT NULL DEFAULT ''," +
                    "created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE secrets (id TEXT PRIMARY KEY, blob TEXT NOT NULL)");
            db.execSQL("CREATE TABLE request_log (" +
                    "id TEXT PRIMARY KEY, ts INTEGER NOT NULL, connection_id TEXT, model TEXT NOT NULL DEFAULT ''," +
                    "task TEXT NOT NULL DEFAULT '', character_id TEXT, status TEXT NOT NULL, error_kind TEXT NOT NULL DEFAULT ''," +
                    "http_code INTEGER NOT NULL DEFAULT 0, ms INTEGER NOT NULL DEFAULT 0, tokens_in INTEGER NOT NULL DEFAULT 0," +
                    "tokens_out INTEGER NOT NULL DEFAULT 0, est INTEGER NOT NULL DEFAULT 0, cost REAL NOT NULL DEFAULT 0," +
                    "retries INTEGER NOT NULL DEFAULT 0)");
            db.execSQL("CREATE INDEX idx_log_ts ON request_log(ts)");
            db.execSQL("CREATE TABLE task_routing (task TEXT PRIMARY KEY, " +
                    "connection_id TEXT NOT NULL REFERENCES api_connections(id) ON DELETE CASCADE)");
            db.execSQL("ALTER TABLE characters ADD COLUMN ai_connection_id TEXT REFERENCES api_connections(id) ON DELETE SET NULL");
        }
        if (from < 5) { // память: журнал событий мира, знания персонажей, сводки, отклонения правил
            db.execSQL("ALTER TABLE events ADD COLUMN world_time TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE events ADD COLUMN location TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE events ADD COLUMN importance INTEGER NOT NULL DEFAULT 2");
            db.execSQL("ALTER TABLE events ADD COLUMN tag TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE events ADD COLUMN rules_status TEXT NOT NULL DEFAULT 'ok'");
            db.execSQL("CREATE TABLE event_participants (" +
                    "event_id TEXT NOT NULL REFERENCES events(id) ON DELETE CASCADE," +
                    "character_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE," +
                    "role TEXT NOT NULL CHECK(role IN ('participant','witness')), PRIMARY KEY(event_id, character_id))");
            db.execSQL("CREATE TABLE knowledge (" +
                    "id TEXT PRIMARY KEY, character_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE," +
                    "event_id TEXT REFERENCES events(id) ON DELETE SET NULL, content TEXT NOT NULL," +
                    "source_type TEXT NOT NULL CHECK(source_type IN ('witnessed','participated','told','document','external','rumor','assumption','inference'))," +
                    "source_character_id TEXT REFERENCES characters(id) ON DELETE SET NULL," +
                    "confidence INTEGER NOT NULL DEFAULT 100 CHECK(confidence BETWEEN 0 AND 100)," +
                    "status TEXT NOT NULL DEFAULT 'confirmed' CHECK(status IN ('confirmed','assumption','rumor','refuted'))," +
                    "is_private INTEGER NOT NULL DEFAULT 0, pinned INTEGER NOT NULL DEFAULT 0, locked INTEGER NOT NULL DEFAULT 0," +
                    "summary_id TEXT, note TEXT NOT NULL DEFAULT '', acquired_at INTEGER NOT NULL)");
            db.execSQL("CREATE INDEX idx_knowledge_char ON knowledge(character_id, acquired_at)");
            db.execSQL("CREATE INDEX idx_knowledge_event ON knowledge(event_id)");
            db.execSQL("CREATE TABLE memory_summaries (" +
                    "id TEXT PRIMARY KEY, character_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE," +
                    "kind TEXT NOT NULL CHECK(kind IN ('period','habit','state')), content TEXT NOT NULL," +
                    "source_ids TEXT NOT NULL DEFAULT '[]', version INTEGER NOT NULL DEFAULT 1, pinned INTEGER NOT NULL DEFAULT 0," +
                    "created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE memory_versions (" +
                    "id TEXT PRIMARY KEY, summary_id TEXT NOT NULL REFERENCES memory_summaries(id) ON DELETE CASCADE," +
                    "version INTEGER NOT NULL, content TEXT NOT NULL, created_at INTEGER NOT NULL)");
            db.execSQL("CREATE TABLE rule_rejections (" +
                    "id TEXT PRIMARY KEY, world_id TEXT NOT NULL REFERENCES worlds(id) ON DELETE CASCADE," +
                    "ts INTEGER NOT NULL, rule TEXT NOT NULL, detail TEXT NOT NULL)");
        }
        if (from < 6) { // симуляция: локации, расписания, состояние мира, несколько моделей на один ключ
            db.execSQL("ALTER TABLE api_connections ADD COLUMN group_id TEXT NOT NULL DEFAULT ''");
            db.execSQL("UPDATE api_connections SET group_id=id");
            db.execSQL("ALTER TABLE events ADD COLUMN detail TEXT NOT NULL DEFAULT ''");
            db.execSQL("CREATE TABLE locations (id TEXT PRIMARY KEY, world_id TEXT NOT NULL REFERENCES worlds(id) ON DELETE CASCADE," +
                    "name TEXT NOT NULL, description TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL)");
            db.execSQL("CREATE INDEX idx_locations_world ON locations(world_id)");
            db.execSQL("CREATE TABLE character_schedule (id TEXT PRIMARY KEY, character_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE," +
                    "start_min INTEGER NOT NULL CHECK(start_min BETWEEN 0 AND 1439), end_min INTEGER NOT NULL CHECK(end_min BETWEEN 0 AND 1440)," +
                    "kind TEXT NOT NULL, activity TEXT NOT NULL, location_id TEXT REFERENCES locations(id) ON DELETE SET NULL)");
            db.execSQL("CREATE INDEX idx_schedule_char ON character_schedule(character_id)");
            db.execSQL("CREATE TABLE character_runtime (character_id TEXT PRIMARY KEY REFERENCES characters(id) ON DELETE CASCADE," +
                    "location_id TEXT REFERENCES locations(id) ON DELETE SET NULL, activity TEXT NOT NULL DEFAULT ''," +
                    "kind TEXT NOT NULL DEFAULT 'idle', since_min INTEGER NOT NULL DEFAULT 0)");
            db.execSQL("CREATE TABLE sim_state (world_id TEXT PRIMARY KEY REFERENCES worlds(id) ON DELETE CASCADE," +
                    "status TEXT NOT NULL DEFAULT 'stopped' CHECK(status IN ('stopped','running','paused'))," +
                    "world_min INTEGER NOT NULL DEFAULT 420, speed REAL NOT NULL DEFAULT 1, mode TEXT NOT NULL DEFAULT 'normal'," +
                    "ai_enabled INTEGER NOT NULL DEFAULT 0, seed INTEGER NOT NULL DEFAULT 1, tick_no INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL DEFAULT 0)");
            db.execSQL("CREATE TABLE pair_cooldown (a_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE," +
                    "b_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE, last_min INTEGER NOT NULL, PRIMARY KEY(a_id, b_id))");
            db.execSQL("CREATE TABLE relationship_changes (id TEXT PRIMARY KEY, from_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE," +
                    "to_id TEXT NOT NULL REFERENCES characters(id) ON DELETE CASCADE, param TEXT NOT NULL, delta REAL NOT NULL," +
                    "reason TEXT NOT NULL, event_id TEXT, world_min INTEGER NOT NULL, ts INTEGER NOT NULL)");
        }
        if (from < 7) { // персонаж-игрок: им управляет пользователь
            db.execSQL("ALTER TABLE characters ADD COLUMN is_player INTEGER NOT NULL DEFAULT 0");
        }
    }
}
