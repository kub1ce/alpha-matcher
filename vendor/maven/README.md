# Закреплённый Matching Engine

Приложение и исходный модуль используют `ru.urfu.alphamatcher:matching-engine-optimized:1.2.13-i3-evidence`. Maven разрешает зависимость из `vendor/maven/` через репозиторий `alpha-matcher-accepted` с обязательной проверкой checksum. В Git сохраняется только эта версия: JAR, POM, SHA1 и SHA256 обоих файлов.

SHA256 JAR: `0d0eca2059339f4636cf5b2a2bfedd03091ab5cb62fd93cb18c38cd7ec052be5`.

Исходный модуль: `experiments/matching-engine-optimized/`. Для обычной сборки приложения достаточно закреплённого артефакта. Изменения движка требуют отдельной версии в POM модуля и зависимости приложения, целевых финансовых тестов и проверки совместимости сохранённых решений.

Сборка и публикация новой версии из корня:

```powershell
.\mvnw.cmd -f experiments/matching-engine-optimized/pom.xml package
python -X utf8 -B tools/dev/publish_engine.py
.\mvnw.cmd package
```

`publish_engine.py` отказывается перезаписывать координаты другим содержимым. Исходный manifest формируется как локальная служебная метаинформация; для сборки приложения он не нужен. При смене версии обновите разрешённый каталог и JAR в корневом `.gitignore`. Параметр `project.build.outputTimestamp` фиксирует время записей engine JAR. Публикация не заменяет проверку фактически встроенной зависимости приложения.

Таблица морфологии и лицензия Petrovich находятся в `src/main/resources/ru/urfu/alphamatcher/experiment/morphology/` исходного модуля и включаются в JAR. Остальные сторонние зависимости объявлены в POM; их лицензии и уведомления сохраняются в соответствующих артефактах.
