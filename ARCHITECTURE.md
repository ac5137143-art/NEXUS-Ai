# ARCHITECTURE
- UI: assets/index.html + app.css + app.js (WebView). DOM строится без innerHTML.
- Мост: Bridge.call(method, argsJson) -> JSON {ok,data|error}. Единственная точка входа WebView -> нативный слой.
- Хранение: NexusDb (SQLiteOpenHelper) — единственный источник истины. DOM-storage в WebView отключён.
- MainActivity: хост WebView, выбор файлов для экспорта/импорта (системный выбор документа), кнопка «назад».
- Будущие модули (см. PROJECT_SPEC.md) добавляются как отдельные Java-классы за Bridge.
