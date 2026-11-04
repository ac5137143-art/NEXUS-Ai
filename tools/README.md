# Автотесты (нужны node, java 11+, python3; Android SDK не нужен)
- ui-smoke-test.js — интерфейс на мини-DOM с поддельным мостом.
- java-tests/ — тесты реального Java-кода. Для запуска нужны заглушки android.* и реализация org.json (были собраны отдельно в среде разработки), см. TEST_PLAN.md.

## Запуск Java-тестов (нужны java 11+, python3)
javac (через `java -m jdk.compiler/com.sun.tools.javac.Main`) -source 11 с файлами: tools/test-env/org-json-impl, tools/test-env/android-stubs, app/src/main/java, tools/java-tests; затем
`java -cp out com.nexus.livingworlds.BridgeTest /tmp/t.db` и `... SimTest /tmp/s.db`. Путь к sqlsrv.py (/tmp/h/sqlsrv.py) зашит в заглушке SQLiteDatabase.
