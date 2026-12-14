# AGENTS.md

このリポジトリは、親エージェントが子エージェントにタスクを委譲するオーケストレーション構成で開発する。

## 構成

| 役割 | プロバイダ | モデル | 設定 |
| --- | --- | --- | --- |
| 親 (オーケストレーター) | Claude (`claudeAgent`) | `claude-opus-5-5` (Claude Opus 5.5) | — |
| 子 (ワーカー) | OpenCode (`opencode`) | `opencode-go/deepseek-v4.1-flash` (DeepSeek V4.1 Flash 1214) | `variant: max` |

- 実行環境: T3 Code
- 子は T3 Code の `delegate_task` で起動する。

## 子への委譲

子を起動するときは、常に次の target を指定する。

```json
{
  "providerInstanceId": "opencode",
  "driverKind": "opencode",
  "model": "opencode-go/deepseek-v4.1-flash",
  "options": { "variant": "max" }
}
```

- effort (`variant`) は常に `max` にする。
- 子には親の会話履歴が渡らない。`task` には目的、対象ファイル、制約、完了条件をすべて書く。
- 同じファイルを触る子を並列に動かさない。並列で動かすときは `isolation: "worktree"` を使う。
- 子の成果物は、親がレビューしてから取り込む。

## 実機 (デバッグ・パフォーマンス計測)

- デバッグとパフォーマンス計測には **XIG05 のみ** を使う。他の端末 (Pixel 10a など) が接続されていても使わない。
- XIG05: Android 16 (API 36)、1220x2712、リフレッシュレート 60/90/120Hz
- adb のシリアルは `24d12b4c`。複数台が接続されているので、adb は常に `-s` で XIG05 を指定する。
  - USB: `adb -s 24d12b4c ...`
  - ワイヤレス: `adb devices` で `adb-24d12b4c-...` と表示されるもの
- 消費電力を測るときは USB を抜き、ワイヤレス adb で操作する。充電中の値は使わない。

## 役割分担

- **親**: 要件の整理、設計、タスク分割、子への指示、レビュー、統合、コミットや PR の作成
- **子**: 親が指示した範囲の実装、テスト、調査
