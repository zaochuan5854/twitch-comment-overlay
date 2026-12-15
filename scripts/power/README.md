# 消費電力の計測スクリプト (`scripts/power/`)

Twitch コメントオーバーレイの描画方式 2 つ (OpenGL ES = `gl`、Canvas = `canvas`) と
ベースライン (`none`) の消費電力を、XIG05 で再現性よく比べるためのスクリプト群。

アプリのコードは変更しない。計測には `:overlay` の計測用
`OverlayDebugActivity` (擬似コメント) を使う。デバッグビルドと benchmark ビルドの
両方で使える。

**消費電力の計測には benchmark ビルドを使う。** デバッグビルドはアプリと Android
フレームワークのコードがインタプリタ実行され、CheckJNI も有効なため、実際の
リリース版より大幅に重く記録される。benchmark ビルドは release と同じ最適化
(R8 / shrinkResources / デバッグ不可) をかけ、デバッグ署名と計測用の
`OverlayDebugActivity`、`<profileable android:shell="true" />` を含む。

## ファイル

| ファイル | 内容 |
| --- | --- |
| `install_benchmark.sh` | benchmark APK をビルドして XIG05 にインストールし、ベースラインプロファイルで AOT コンパイルする |
| `measure.sh` | 1 条件を計測し、`results/<日時>_<label>.json` と `.pftrace` を保存する |
| `run_matrix.sh` | `none`、`gl`/`canvas` × rate 1/10/30 (preset/fps/lowres/ADPF/pacing の指定可) を各 2 回 (交互の順) 計測し、Markdown の表を出す |
| `analyze.py` | Perfetto トレース (`android.power`) から平均電流・電圧・電力を出す |
| `README.md` | このファイル |

`results/` と `.tools/` (ローカルの trace_processor) は `.gitignore` に入っている。

## 前提・準備

### 1. trace_processor の用意 (初回のみ)

`analyze.py` は Perfetto 公式の `trace_processor` を使う。**システム全体にはインストールしない。**
リポジトリ内の `.tools/` (gitignore 対象) に公式のラッパーを置く:

```bash
mkdir -p scripts/power/.tools
curl -fsSL -o scripts/power/.tools/trace_processor https://get.perfetto.dev/trace_processor
chmod +x scripts/power/.tools/trace_processor
scripts/power/.tools/trace_processor --version
```

初回実行時にラッパーが `~/.local/share/perfetto/prebuilts/` (リポジトリ外) に
`trace_processor_shell` をダウンロードする。オフラインの場合は別途入手した
`trace_processor_shell` のパスを環境変数 `TRACE_PROCESSOR` に指定する。
Python 3 も必要 (`analyze.py` と結果の集計で使う)。

### 2. アプリと端末

- 実機は **XIG05 のみ** (Android 16 / API 36、adb シリアルは `24d12b4c` を含むもの)。
  シリアルは `adb devices` から自動で選び、ワイヤレス (`adb-24d12b4c-...`) を
  USB (`24d12b4c`) より優先する。`--serial <serial>` または環境変数 `POWER_SERIAL` で
  上書きできるが、`24d12b4c` を含まないシリアルや `ro.product.model != XIG05` の端末は拒否する。
- 計測用の benchmark ビルドを端末に入れる (推奨)。手順は下の
  「benchmark ビルドでの計測」を参照。デバッグビルドでも計測できるが、
  値はリリース版より重くなる。
  パッケージが未インストールのときは `POWER_APK` の APK を自動でインストールする
  (既定は `app/build/outputs/apk/debug/app-debug.apk`)。
- `measure.sh` は毎回次の権限を冪等に付与する:
  - `appops set io.github.zaochuan5854.twitchoverlay SYSTEM_ALERT_WINDOW allow`
  - `pm grant io.github.zaochuan5854.twitchoverlay android.permission.POST_NOTIFICATIONS`
- root は不要。Perfetto の設定とトレースは `/data/misc/perfetto-configs`、
  `/data/misc/perfetto-traces` に一時的に置き、終了時に削除する。

### 3. 計測本番の前提 (重要)

- **USB を抜き、ワイヤレス adb で計測する。**
  `measure.sh` は `dumpsys battery` で充電状態 (AC/USB/Wireless powered、`status`) を
  計測の前後で確認し、充電中なら `valid: false` / `invalid_reasons: ["charging"]` を付けて警告する。
  充電中・USB 接続中の数値は比較に使わないこと。
- **画面の状態を固定する。** `measure.sh` は開始前に設定を保存し、次を設定する:
  - 明るさの自動調整をオフ (`screen_brightness_mode = 0`)
  - 明るさを固定値 (`screen_brightness = 128`、環境変数 `POWER_BRIGHTNESS` で変更可)
  - 画面オフまでの時間を最大 (`screen_off_timeout = 2147483647`)
  - 画面を起動してロック画面を解除 (`KEYCODE_WAKEUP`、`wm dismiss-keyguard`)
  - 終了時 (正常終了・エラー・Ctrl-C のいずれでも) 元の値に戻し、アプリを停止 (`am force-stop`) する。
- 端末を動かさない・通知が来ない・向きが変わらないなど、他の条件を揃える。
  ベースライン `none` はアプリを `am force-stop` した状態。
- `measure.sh` が計測する内容:
  - Perfetto: `android.power` (電流・電圧・残量・クーロンカウンタ、`battery_poll_ms: 250`)、
    `linux.process_stats`、`linux.sys_stats` (`STAT_CPU_TIMES`)
  - 計測前後のアプリ各スレッドの CPU 時間 (`/proc/<pid>/task/*/stat` の utime+stime、tid で突き合わせ)
  - 計測中の画面リフレッシュレート (`dumpsys SurfaceFlinger` の `activeMode`、補助に `dumpsys display`)
  - 計測中のアプリの層の合成方式 (Device/Client、`dumpsys SurfaceFlinger` の composition list を pid で対応付け)
  - 充電状態 (`dumpsys battery`)
- XIG05 では Perfetto の `android.power` で `batt.current_ua` / `batt.voltage_uv` /
  `batt.power_mw` / `batt.capacity_pct` / `batt.charge_uah` が取得できることを確認済み
  (root 不要、`/sys/class/power_supply/battery/current_now` は読めないが不要)。
  `batt.current_ua` は XIG05 では充電中に負の値になる (放電時は符号が逆になり得る) ため、
  `analyze.py` は平均電流・電力を絶対値で計算し、符号付き平均も `avg_signed_current_ma` に残す。

## benchmark ビルドでの計測

消費電力と CPU の計測は benchmark ビルドで行う。

- `:app` の `benchmark` ビルドタイプ: `release` を元に R8 (minify + shrinkResources)
  を有効化、`isDebuggable = false`、デバッグ署名。`<profileable android:shell="true" />`
  付き (simpleperf / Perfetto で CPU プロファイルを取れる)。
- `:overlay` の `benchmark` ビルドタイプ: debug ソースセットの
  `OverlayDebugActivity` と擬似コメントをソースセット設定で共有する。release には含めない。
- `androidx.profileinstaller` と手書きの `baseline-prof.txt` (`:app` と `:overlay`) を
  含み、APK の `assets/dexopt/baseline.prof` / `baseline.profm` にプロファイルが入る。
  プロファイルは `overlay.engine.**` / `overlay.render.**` / `danmaku.**` /
  `twitch.chat.**` / オーバーレイのサービスとウィンドウ、コルーチンと OkHttp の
  WebSocket 受信経路をワイルドカード規則 (`L.../**;` と `HSPL.../**->**(**)**`) で覆う。

### インストールと AOT コンパイル

```bash
scripts/power/install_benchmark.sh --serial <XIG05 の adb シリアル>
# または
POWER_SERIAL=<XIG05 の adb シリアル> scripts/power/install_benchmark.sh
```

- シリアルは **必須** (`--serial` または環境変数 `POWER_SERIAL`)。未指定ならエラーになる。
  `24d12b4c` を含まないシリアルと `ro.product.model != XIG05` の端末は拒否する。
- 動作:
  1. `./gradlew :app:assembleBenchmark`
  2. `adb -s <serial> install -r app/build/outputs/apk/benchmark/app-benchmark.apk`
  3. `adb -s <serial> shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE io.github.zaochuan5854.twitchoverlay/androidx.profileinstaller.ProfileInstallReceiver`
     で APK 埋め込みの `assets/dexopt/baseline.prof` を端末のプロファイルディレクトリに適用する
  4. `adb -s <serial> shell cmd package compile -m speed-profile -f io.github.zaochuan5854.twitchoverlay`
     でベースラインプロファイルに基づく AOT コンパイルを即時に行い、計測を定常状態で始める
  5. コンパイル結果と `dumpsys package dexopt` の状態を表示する
- JAVA_HOME が未設定で `/home/user/android-sdk/android-studio/jbr` があればそれを使う。
  初回は `local.properties` に `sdk.dir` を設定しておく (コミットしない)。

### 計測

インストール後は通常どおり `measure.sh` / `run_matrix.sh` を実行する。

```bash
scripts/power/measure.sh gl_10 gl 10 300 60
MATRIX_RENDERERS="none gl" bash scripts/power/run_matrix.sh 180 60
```

- benchmark はデバッグ不可だが、`measure.sh` は `run-as` を使わず、デバッグ可能で
  あることも前提にしていない (`am start` / `force-stop` / `pidof` / `dumpsys` /
  `/proc/<pid>/task/*/stat` のみ)。そのまま動く。
- benchmark が未インストールで `measure.sh` に自動インストールさせたい場合は、
  `POWER_APK` に benchmark APK を指定する (既定は debug APK のまま):

  ```bash
  POWER_APK=app/build/outputs/apk/benchmark/app-benchmark.apk \
    scripts/power/measure.sh gl_10 gl 10 300 60
  ```

- benchmark を再インストールしたら、毎回 `install_benchmark.sh` を実行して
  `speed-profile` コンパイルをやり直す。プロファイル更新後に再コンパイルしないと
  端末のコンパイル状態が古いままになる。

## 使い方

### 1 条件を計測する

```bash
scripts/power/measure.sh <label> <renderer: gl|canvas|none> <rate> [duration_s=300] [warmup_s=60]
```

例:

```bash
# ベースライン (オーバーレイ停止)
scripts/power/measure.sh baseline none 0 300 60

# GL で擬似コメント 10 件/秒
scripts/power/measure.sh gl_10 gl 10 300 60

# Canvas で擬似コメント 10 件/秒
scripts/power/measure.sh canvas_10 canvas 10 300 60

# 短い動作確認 (warmup 5 秒 + 計測 20 秒)
scripts/power/measure.sh test_none none 0 20 5
scripts/power/measure.sh test_gl10 gl 10 20 5
scripts/power/measure.sh test_canvas10 canvas 10 20 5
```

- `label` は結果ファイル名に使われる (`[A-Za-z0-9._-]` 以外は `_` に置換)。
- `--serial <serial>` でシリアルを明示指定できる。
- パッケージが未インストールのときだけ `POWER_APK` の APK を自動インストールする
  (既定は `app/build/outputs/apk/debug/app-debug.apk`)。すでにインストール済みの
  場合は再インストールしない。
- 環境変数 `POWER_PRESET=<performance|balance|battery|custom>` を指定すると、
  オーバーレイ開始時に `--es preset` を渡す。省略時は指定しない (端末の保存値のまま)。
  結果 JSON の `conditions.preset` に記録される (未指定なら `null`)。
  例: `POWER_PRESET=battery scripts/power/measure.sh gl_10_battery gl 10 180 60`
- 環境変数 `POWER_FPS=<fps>` (正の整数) を指定すると、オーバーレイ開始時に `--ei fps` を渡す。
  fps は端末の選択肢 (画面のリフレッシュレートを整数の約数で割った値) のうち最も近いものに
  カスタムプリセットとして保存される (例: 120Hz で 60 → divisor 2、30 → divisor 4)。
  `POWER_PRESET` と併用すると、プリセットの解決値を起点にしたカスタムになる。
  省略時は指定しない (端末の保存値のまま)。結果 JSON の `conditions.fps` に記録される (未指定なら `null`)。
- 環境変数 `POWER_LOWRES=<true|false>` / `POWER_ADPF=<true|false>` を指定すると、
  オーバーレイ開始時に `--ez lowres` / `--ez adpf` を渡す。省略時は指定しない (端末の保存値のまま)。
  プリセットの値と違う値を指定した場合はカスタムプリセットになる。
  結果 JSON の `conditions.lowres` / `conditions.adpf` に記録される (未指定なら `null`)。
- 環境変数 `POWER_PACING=<choreographer|present>` を指定すると、オーバーレイ開始時に
  `--es pacing` を渡す。設定には保存されない (省略時は既定の `present`)。
  結果 JSON の `conditions.pacing` に記録される (未指定なら `null`)。
- 計測終了時 (エラーや Ctrl-C の場合も含む) に、保存設定をプリセット `バランス`
  (ADPF on / lowres off) に戻し、オーバーレイを停止する。
- 例:

  ```bash
  # バッテリープリセットで GL 10 件/秒
  POWER_PRESET=battery scripts/power/measure.sh gl_10_battery gl 10 180 60

  # fps 60 (最も近い約数のカスタム)・低解像度・choreographer 方式で GL 10 件/秒
  POWER_FPS=60 POWER_LOWRES=true POWER_PACING=choreographer \
    scripts/power/measure.sh gl_10_lowres_choreo gl 10 180 60
  ```
- 何度も計測を続ける場合は電池残量・温度の変化に注意し、`run_matrix.sh` のように交互の順で回す。
- 出力は `scripts/power/results/<日時>_<label>.json` と同名の `.pftrace`。
  標準出力の最後に `RESULT_JSON=<path>` を出す。充電中など無効な結果には警告と `INVALID` が付く。

### 全条件をまとめて計測する

```bash
scripts/power/run_matrix.sh [duration_s=300] [warmup_s=60]
```

- 条件: `none` (ベースライン)、`gl` と `canvas` の rate 1 / 10 / 30 の 7 条件を各 2 回。
- 環境変数 `MATRIX_RENDERERS` で対象を絞れる (既定 `"none gl canvas"`。例: `MATRIX_RENDERERS="none gl"`)。
- 環境変数 `MATRIX_RATES` (既定 `"1 10 30"`) でレートを絞れる (例: `MATRIX_RATES="10"`)。
- 環境変数 `MATRIX_PRESETS` (例: `"performance balance battery"`) を指定すると、
  `gl`/`canvas` の各 rate を電力プリセットごとに測る。
  ラベルは `gl_10_balance_r1`、表の条件名は `gl rate=10 preset=balance`。
  `none` はプリセットに依らないので 1 条件のまま。省略時は指定しない。
- 環境変数 `MATRIX_FPS` (例: `"60 120"`) を指定すると、`gl`/`canvas` の各 rate を fps ごとに測る
  (ラベルは `gl_10_fps60_r1`、表の条件名は `gl rate=10 fps=60`)。fps は最も近い選択肢の約数を
  持つカスタムプリセットとして保存される。`none` は fps に依らないので 1 条件のまま。
  省略時は従来どおり fps を指定しない。
- 環境変数 `MATRIX_LOWRES` / `MATRIX_ADPF` (それぞれ `true`/`false` の空白区切り) と
  `MATRIX_PACING` (`choreographer`/`present` の空白区切り) も指定できる。指定した次元の直積を測り、
  ラベルには `_lowres` (true)、`_noadpf` (false)、`_choreo` (choreographer) が付く
  (例: `gl_10_fps60_lowres_r1`, `gl_10_fps60_choreo_r1`)。省略時は従来どおり指定しない。
  例: `MATRIX_RENDERERS="none gl" MATRIX_RATES="10" MATRIX_PRESETS="performance balance battery" \
  bash scripts/power/run_matrix.sh 180 60`
- 順番による偏りを減らすため、前半は順方向、後半は逆方向で回す:
  `none, gl1, gl10, gl30, canvas1, canvas10, canvas30, canvas30, canvas10, canvas1, gl30, gl10, gl1, none`
- matrix の計測終了時 (エラーや Ctrl-C で終了した場合も含む) に、保存設定をプリセット `バランス`
  (ADPF on / lowres off) に戻し、オーバーレイを停止する。
- 最後に条件ごとの平均電力、ベースラインとの差 (mW)、CPU 秒/分、リフレッシュレート、合成方式の
  Markdown 表を標準出力に出し、`results/<日時>_matrix_summary.md` にも保存する。
- デフォルト (`300s` + `60s` × 14 回) は約 84 分。DESIGN.md 8 章に合わせるなら
  `scripts/power/run_matrix.sh 600 120` (2 分慣らし + 10 分計測)。
- 動作確認用の短い 1 周は `scripts/power/run_matrix.sh 5 2` (約 3 分)。
  ただし充電中は全ての結果が無効になる。

### トレースだけ集計する

```bash
python3 scripts/power/analyze.py scripts/power/results/20261215-072413_verify_none.pftrace
python3 scripts/power/analyze.py <trace.pftrace> --out summary.json
```

`trace_processor` は `TRACE_PROCESSOR` → `scripts/power/.tools/trace_processor{,_shell}` →
`~/.local/share/perfetto/prebuilts/trace_processor_shell-*` → `PATH` の順で探す。
電池カウンタがトレースに無い場合はエラーで終了する (設定の `android.power` を確認すること)。

## 結果の読み方

`measure.sh` の結果 JSON の主な項目:

| 項目 | 意味 |
| --- | --- |
| `conditions.renderer` / `rate` / `preset` / `fps` / `lowres` / `adpf` / `pacing` / `duration_s` / `warmup_s` | 計測条件 (`preset` / `fps` / `lowres` / `adpf` / `pacing` は未指定なら `null`) |
| `valid` / `invalid_reasons` | 有効かどうか。充電中は `charging` で無効 |
| `charging` / `battery_state` | 計測前後の `dumpsys battery` (AC/USB/Wireless powered、status、level、voltage、temperature)。前後どちらかが充電中なら無効 |
| `avg_current_ma` | 平均電流の大きさ (mA)。`avg_signed_current_ma` に符号付き平均も残す |
| `avg_voltage_mv` / `avg_power_mw` | 平均電圧 (mV) / 平均電力 (mW)。電力は Perfetto の `batt.power_mw` (= abs(current × voltage)) の平均 |
| `power` | サンプル数、ばらつき (min/max/std)、容量・クーロンカウンタの開始/終了など |
| `app_cpu.total_cpu_seconds_per_min` | アプリ全体の CPU 秒/分 (計測前後の `/proc/<pid>/task/*/stat` 差分を計測時間で正規化) |
| `app_cpu.threads` | 各スレッドの `tid`、`name`、`cpu_seconds`、`cpu_seconds_per_min`。スレッド名は重複・15 文字切り詰めがあるため `tid` で対応付ける |
| `refresh_rate_hz` / `display` | 計測中の画面リフレッシュレート (SurfaceFlinger の `activeMode`。開始/終了の 2 回)。`app_requested_fps` はアプリが要求した fps (例: GL は 60) |
| `composition_mode` / `display.samples[].layers` | アプリの層の合成方式。`DEVICE` = HWC (GPU 合成なし)、`CLIENT` = GPU/クライアント合成、`none` = アプリ層なし (ベースライン) |
| `device` / `trace_file` / `perfetto_config` | 端末・シリアル・トランスポート (wireless/usb)、トレースファイル、設定 |

`run_matrix.sh` の表:

- **平均電力 (mW)**: 同じ条件の 2 回の平均 (有効な回があればそれを優先)。
- **ベースライン差 (mW)**: 「その条件の平均電力 − `none` の平均電力」。正ならベースラインより消費が大きい。
- **CPU (秒/分)**: アプリ全体の CPU 時間。スレッド別は各結果 JSON を参照。
- **有効**: 有効な回数 / 試行回数。無効理由 (`charging` など) も表示する。
  無効な結果が含まれる場合は表の下に警告が出る。充電中の数値は参考にしないこと。

## 注意点

- 充電中・USB 接続中の値は使わない (`charging` / `valid` を確認)。本番は USB を抜いてワイヤレス adb で行う。
- XIG05 の画面リフレッシュレートは条件や時間で 60/90/120 Hz に切り替わることがある。
  結果 JSON の `refresh_rate_hz` と `app_requested_fps` を確認し、比較時はリフレッシュレートの差にも注意する。
- アプリの層が `dumpsys SurfaceFlinger` の composition list に見つからない場合は
  `overlay_layer_not_found` で無効になる。オーバーレイが表示されていない状態の計測は信用しない。
- 計測終了時にオーバーレイは停止 (`am force-stop`) され、保存設定はプリセット `バランス`
  (ADPF on / lowres off) に戻り、明るさ・自動調整・画面オフ時間は元に戻る。
  強制終了された場合は手動で `settings put system screen_brightness ...` 等を確認すること。
- フレームレートは画面のハードウェアリフレッシュレートを整数 d で割った値
  (fps = hz / d) だけが選択肢になる。`POWER_FPS` / `MATRIX_FPS` に指定した fps は
  最も近い選択肢の divisor に変換される (120Hz なら 120/60/30 → d=1/2/4)。
