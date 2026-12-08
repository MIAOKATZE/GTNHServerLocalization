# GTNHServerLocalization 约定与入口

- 版本与构建以 `gradle.properties`、`dependencies.gradle` 与 `ServerLocalization.java`（`@Mod(dependencies="before:gregtech")`）为准。
- 门禁：`python -B -X utf8 ../tools/mod_lint.py --repo . --check-lang-copy` 与 `./gradlew check`。
