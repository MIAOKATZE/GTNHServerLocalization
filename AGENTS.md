# GTNHServerLocalization 约定与入口

- 主入口：`ServerLocalization.java`（服务端动态注入语言表，无仓内 `.lang` 文件）与 `mixin/S02PacketChatMixin.java`。
- 门禁：`python -B -X utf8 tools/verify_localization_boundaries.py --with-mod-lint` 与 `./gradlew check`。
