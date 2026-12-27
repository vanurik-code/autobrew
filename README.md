# AutoBrewer для Minecraft 1.21.11 (Fabric, Java 21)

Клиентский мод с удобной **GUI-менюшкой** и командами `/ab` для автоматической варки **всех ванильных зелий Minecraft 1.21.11** (включая зелья *Tricky Trials* 1.21, а также модификаторы `splash` и `lingering`).

## Что умеет мод
- Берёт расходники из отмеченного `input`-сундука/бочки (бутылочки воды, огненный порошок, незер-нарост, основные ингредиенты, редстоун/светопыль/порох/драконье дыхание).
- Автоматически обслуживает любое количество зельеварок: заправляет топливо (слот 4), забирает готовые зелья (слоты 0–2), загружает бутылочки и **следующий** правильный ингредиент строго по цепочке рецепта (проверка через `DataComponentTypes.POTION_CONTENTS`).
- Выгружает готовые зелья по множеству выходных сундуков/бочек, пропуская полные.
- Безопасно ставится на паузу при ручном открытии любого экрана/меню паузы.
- Сохраняет все координаты, выбранный рецепт, модификатор, задержку и счётчик сваренных зелий в `config/autobrewer.json`.

## Управление и GUI-меню
- **`O`** — открыть встроенную GUI-менюшку `AutoBrewerScreen` (также открывается по `/ab`, `/ab menu` или через **Mod Menu**).
- **`B`** — быстрый старт / стоп автоварки.
- Обе клавиши переназначаются в стандартных настройках управления Minecraft (категория **AutoBrewer**).

## Команды `/ab`
- `/ab` или `/ab menu` — открыть GUI-меню.
- `/ab input` — отметить сундук/бочку под прицелом как источник расходников.
- `/ab stand add` / `/ab stand clear` — добавить/очистить зельеварки.
- `/ab output add` / `/ab output clear` — добавить/очистить выходные сундуки/бочки.
- `/ab scan [radius]` — авто-сканирование зельеварок и сундуков/бочек вокруг игрока (по умолчанию радиус 6, максимум 12).
- `/ab recipe <name> [normal|splash|lingering]` — выбрать рецепт (есть tab-автодополнение!).
- `/ab recipes` — вывести все доступные рецепты по категориям.
- `/ab start` / `/ab stop` — запустить/остановить бота.
- `/ab status` — текущий этап, рецепт, координаты, счётчик сваренных зелий.
- `/ab delay <ticks>` — задержка между действиями (1–40 тиков, по умолчанию 4).

## Каталог рецептов (все ванильные зелья 1.21.11)
Ко всем рецептам можно добавить модификатор `splash` (порох) или `lingering` (порох + дыхание дракона):
- **Базовые:** `awkward`, `mundane`, `thick`
- **Положительные:** `fire_res`, `fire_res_long`, `night_vision`, `night_vision_long`, `invis`, `invis_long`, `water_breathing`, `water_breathing_long`, `slow_falling`, `slow_falling_long`, `swiftness`, `swiftness_long`, `swiftness2`, `leaping`, `leaping_long`, `leaping2`, `strength`, `strength_long`, `strength2`, `healing`, `healing2`, `regen`, `regen_long`, `regen2`, `turtle_master`, `turtle_master_long`, `turtle_master2`
- **Негативные:** `poison`, `poison_long`, `poison2`, `harming`, `harming2`, `slowness`, `slowness_long`, `slowness4`, `weakness`, `weakness_long`
- **1.21 Испытания (Tricky Trials):** `wind_charged`, `weaving`, `oozing`, `infested`

## Версии зависимостей (проверено)
- Minecraft: `1.21.11`
- Java: `21`
- Fabric Loader: `0.18.6` (минимум `>=0.18.0`)
- Yarn Mappings: `1.21.11+build.6`
- Fabric API: `0.141.2+1.21.11`
- Fabric Loom: `1.14-SNAPSHOT` (требует Gradle 9.2)
- Mod Menu (опционально, `modCompileOnly`): `17.0.0`

## Сборка `.jar`
В локальном окружении с установленной **Java 21** и **Gradle 9.2+** (или Gradle Wrapper):
1. Распакуй архив `autobrewer-1.21.11-fabric.zip`.
2. Если в архиве нет `gradle/wrapper/gradle-wrapper.jar`, выполни `gradle wrapper --gradle-version 9.2.0` (или просто `gradle build`).
3. Выполни `./gradlew build` (Linux/macOS) или `gradlew.bat build` (Windows).
4. Готовый мод появится в `build/libs/autobrewer-1.0.0.jar` — скопируй его вместе с **Fabric API** в папку `.minecraft/mods/`.

## Сборка через GitHub (без Gradle и Java)
1. Создай новый репозиторий на GitHub и загрузи в него содержимое папки `autobrewer-1.21.11-fabric` (включая скрытую папку `.github/workflows/build.yml`).
2. Открой вкладку **Actions** → выбери **Build AutoBrewer** (сборка запустится автоматически при push в `main`/`master` или вручную кнопкой **Run workflow**).
3. После успешного завершения скачай артефакт **`autobrewer-1.21.11-jar`** — внутри будет готовый `.jar` для папки `.minecraft/mods/`.
