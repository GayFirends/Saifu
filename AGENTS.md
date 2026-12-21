# Workspace Agent Rules

## Git 推送策略

本仓库配置了两个远程地址：
- `origin`：私有 Gitea 仓库（默认上游，日常优先推送）
- `github`：GitHub 仓库（阶段性同步）

请始终遵守以下提交流程：

1. **每完成一步自动推送私有 Gitea（`origin`）**
   - 每当完成一个明确的开发、修复或配置步骤并验证通过后，自动检查 `git status`，确保没有未忽略的构建产物或敏感文件。
   - 使用简洁清晰的提交信息执行 `git commit`，并自动执行 `git push origin <当前分支>`（默认 `main`），无需等待用户再次催促。
2. **大步骤 / 里程碑完成后推送 GitHub（`github`）**
   - 仅在完成一个大步骤、完整功能阶段或重要里程碑（且已先推送到 `origin`）后，再同步推送到 `github`（`git push github <当前分支>`）。
   - 日常小步改动不要自动推送到 `github`。
3. **敏感信息保护**
   - 严禁将任何 Token、密码、签名密钥（`*.jks`、`*.keystore`、`keystore.properties`）或本机环境文件（`local.properties`）写入代码或提交到仓库。
