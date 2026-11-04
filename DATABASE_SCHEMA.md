# DATABASE_SCHEMA (версия 7)
worlds(id PK, name, description, kind, created_at, updated_at)
characters(id PK, world_id FK CASCADE, name, role, age, description, goal[устарело], gender, species, appearance, motivation, habits, schedule, restrictions, created_at, updated_at)
character_traits(character_id FK CASCADE, trait_id, intensity 0..100; PK(character_id, trait_id))   -- trait_id: встроенный 'код.N' или 'c.<uuid>'
character_archetypes(character_id FK CASCADE, archetype_id, intensity 0..100; PK(...))
character_goals(id PK, character_id FK CASCADE, text, priority 1..3, status active|done, created_at)
custom_traits(id PK 'c.<uuid>', name, category, description, created_at)
custom_archetypes(id PK 'c.<uuid>', name, description, created_at)
character_state(character_id FK CASCADE, kind need|emotion, key, value 0..100; PK(character_id, kind, key))
relationships(from_id FK CASCADE, to_id FK CASCADE, param, value 0..100; PK(from_id,to_id,param), from_id<>to_id)   -- асимметрично
world_rules(id PK, world_id FK CASCADE, category absolute|conditional|preference|soft|plot, text, created_at)
events(id PK, world_id FK CASCADE, kind, text, created_at)
settings(key PK, value)   -- active_world, ui.reduce_motion
Встроенный каталог (черты, архетипы, шаблоны) живёт в assets/catalog.js; ID встроенных черт — только добавлять в конец списков.
Миграции: NexusDb.migrate(db, from) — блоки `if (from < N)`.

## Версия 4 (ИИ)
api_connections(id PK, name, provider, format, base_url, auth_type, auth_header, extra_headers JSON, model, timeout_ms, price_in, price_out, enabled, last_status, last_error, created_at, updated_at)
secrets(id PK = id подключения, blob = AES-GCM шифртекст; ключ шифрования в Android Keystore)
request_log(id PK, ts, connection_id, model, task, character_id, status ok|error|blocked, error_kind, http_code, ms, tokens_in, tokens_out, est, cost, retries)  -- без текста запросов
task_routing(task PK, connection_id FK CASCADE); characters.ai_connection_id FK SET NULL
## Версия 5 (память)
events += world_time, location, importance 1..4, tag, rules_status; kind: system|world|conversation|thought
event_participants(event_id FK, character_id FK, role participant|witness)
knowledge(id PK, character_id FK, event_id FK SET NULL, content, source_type, source_character_id FK SET NULL, confidence, status confirmed|assumption|rumor|refuted, is_private, pinned, locked, summary_id, note, acquired_at)
memory_summaries(id PK, character_id FK, kind period|habit|state, content, source_ids JSON, version, pinned, ...), memory_versions(summary_id FK, version, content)
rule_rejections(id PK, world_id FK, ts, rule, detail)
settings: active_world, ai.default_connection, budget.* , ui.reduce_motion

## Версия 6 (симуляция, группы моделей)
api_connections += group_id (общий ключ: secrets.id = group_id); events += detail (реплики разговора)
locations(id PK, world_id FK CASCADE, name, description)
character_schedule(id PK, character_id FK CASCADE, start_min 0..1439, end_min 0..1440 (start>end = через полночь), kind sleep|eat|work|social|leisure|rest|other, activity, location_id FK SET NULL)
character_runtime(character_id PK FK, location_id FK SET NULL, activity, kind, since_min)
sim_state(world_id PK FK, status stopped|running|paused, world_min, speed, mode, ai_enabled, seed, tick_no, updated_at)
pair_cooldown(a_id, b_id, last_min), relationship_changes(from_id, to_id, param, delta, reason, event_id, world_min, ts)
Значения потребностей/эмоций/отношений теперь могут быть дробными (REAL).

## Версия 7 (игрок)
characters += is_player (0/1; в мире не больше одного, обеспечивается Bridge.setPlayer)
