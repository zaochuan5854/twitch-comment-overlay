# 設計書: Twitch コメントオーバーレイ (Android)

Twitch 配信のチャットコメントを、Android のオーバーレイウィンドウ上にニコニコ動画風に流すアプリ。
**最優先要件は低消費電力**。Flutter 版は消費電力が大きく実用に耐えなかったため、Kotlin ネイティブで作り直す。

## 1. 要件

### 機能
- 1 チャンネルのチャットを受信し、コメントを右から左へ流す。閲覧専用 (投稿しない、ログインしない)。
- ユーザー名は表示しない。
- Twitch エモート (スタンプ) は文中にインライン画像として表示する (設定で非表示可)。
- チャンネルは配信者名の検索から選ぶ。配信中を上位に表示し、タップで開始する。
- 通知から一時停止・停止できる。

### 設定項目

| 項目 | 範囲 | 初期値 |
| --- | --- | --- |
| 流れる時間 D (画面を横切る秒数) | 2〜10 秒 | 4 秒 |
| 電力プリセット | パフォーマンス / バランス / バッテリー / カスタム | バランス |
| フレームレート | 画面のリフレッシュレート hz を整数 d で割った fps (hz/d ≥ 28) | プリセット依存 |
| 文字サイズ | sp 指定 | 画面高さで約 12 段になるサイズ |
| 表示範囲 (画面上端から何 % まで) | 10〜100 % | 100 % |
| 最大同時表示数 | 10〜300 (プリセットでは 100 / 50 / 30) | 50 |
| エモート表示 | ON / OFF (プリセットでは ON) | ON |
| 文字の色 | 10 色のプリセット + 任意の RGB (16 進) | 白 |
| 縁取りの色 | 10 色のプリセット + 任意の RGB (16 進) | 黒 |
| 不透明度 | 10〜100 % | 100 % |
| タップを確実に通す (アクセシビリティ互換モード) | OFF / ON (システム設定で切替) | OFF |
| CPU の省電力ヒント (ADPF) | ON / OFF (プリセットでは ON) | ON |
| 低解像度描画 (GL 版のみ、0.75 倍) | カスタムのみ ON / OFF | OFF |

#### 電力プリセット

| 項目 | パフォーマンス | バランス (既定) | バッテリー |
| --- | --- | --- | --- |
| フレームレート | d=1 (fps = hz) | 72fps 以下の最大の選択肢 | 36fps 以下の最大の選択肢 (無ければ最小の選択肢) |
| 最大同時表示数 | 100 | 50 | 30 |
| エモート表示 | ON | ON | ON |
| ADPF | ON (`setPreferPowerEfficiency(false)`) | ON (`setPreferPowerEfficiency(true)`) | ON (`setPreferPowerEfficiency(true)`) |
| 低解像度描画 | OFF | OFF | OFF |

- **カスタム**では、フレームレートの divisor d、最大同時表示数、エモート表示、ADPF、低解像度描画を自由に設定できる。低解像度描画はカスタムにだけあり、初期値は OFF。カスタムのフレームレートは fps ではなく divisor d で保存し、現在の画面の選択肢に無い d のときは、その d だったときの fps (hz/d) に最も近い選択肢を使う。カスタムの ADPF の `setPreferPowerEfficiency` は true。
- 非カスタムプリセットでプリセット管理項目のどれかを編集すると、そのプリセットの解決値を起点に編集を適用してカスタムに切り替わる。プリセットを選び直すとそのプリセットの値に戻り、カスタムの値は最後に編集した内容を保持してカスタムを選んだときに復元する。
- 見た目の設定 (流れる時間・文字サイズ・色・不透明度・表示範囲) はどのプリセットにも含まれず、プリセットを切り替えても変わらない。

#### フレームレートの選択肢 (divisor)

- 固定の fps 一覧 (30/60/90/120) は画面のリフレッシュレートを割り切れないことがあり、例えば 90Hz で 60fps にするとフレーム間隔が 1 vsync と 2 vsync を交互に取ってガタつく。そこで、画面のハードウェアリフレッシュレート hz を整数 d で割った値 (fps = hz/d) だけを選択肢にする。整数 d ならフレーム間隔は常に d × vsync 周期で揃い、端数の持ち越しがない。エンジンの目標間隔は、解決後の fps の理想間隔を現在の実測 vsync 周期の整数倍に四捨五入して求め、プレゼントペーシングが測った実際の vsync 周期を使う (画面のモードが下がっても設定 fps を保つ)。
- hz には現在のモードの値ではなく、現在のモードと同じ物理サイズ (幅・高さ) の `Display.getSupportedModes()` のうち最大のリフレッシュレートを使う。アプリが 60fps を要求すると現在のモードが 60Hz に落ちることがあるため。119.99 のような値は表示時に 120 へ丸める。
- 選択肢は `hz/d ≥ 28` を満たす d = 1, 2, 4。d = 3 は `hz/3` が 28〜32 に収まり、かつ d = 2, 4 のどちらも 28〜32 に入らないときだけ加える (例: 90Hz → 90, 45, 30 / 120Hz → 120, 60, 30 / 144Hz → 144, 72, 36)。非整数 fps (165Hz の 82.5, 41.25) もそのまま使う。
- 例: 120Hz では パフォーマンス 120 / バランス 60 / バッテリー 30、144Hz では 144 / 72 / 36。

- 設定変更は、変更後に到着したコメントから反映する (流れているコメントはそのまま流れきる)。ただし不透明度と表示範囲はウィンドウの属性なので即座に反映する。
- 不透明度はオーバーレイウィンドウの `alpha` に掛けて適用する (描画コストなし)。通常モードではウィンドウの alpha に上限 (通常 0.8、7 章) があるため、実際の不透明度は「上限 × 設定値」になる。互換モード (アクセシビリティ) が有効なときは上限がなく、設定値がそのまま (最大 100%) 反映される。設定画面に現在のモードに応じた上限を表示する。
- 文字の色と縁取りの色は、コメントをビットマップ化するときに使う。
- 設定は Jetpack DataStore (Preferences) に保存する。旧 `fps` キーなどは読まない (未リリースなので移行しない)。
- ADPF (`PerformanceHintManager`、API 31 以降) は、描画スレッドの 1 フレームの実時間と目標時間 (d × 実測 vsync 周期) を OS に伝え、OS が CPU のクロックやコアを低めに選べるようにする。効果を比べられるよう ON / OFF できる。API 35 以降は `setPreferPowerEfficiency` を渡し、パフォーマンスプリセットだけ false、それ以外は true にする。
- 低解像度描画は、描画バッファを縦横 0.75 倍にして表示側で拡大する。GPU とメモリ帯域の負荷が減る代わりに文字が少しぼやける。カスタムプリセットでのみ設定でき、既定は OFF。

### 非機能
- 公開ストアには出さない。GitHub Actions でタグ push 時に署名済み APK を GitHub Release に添付する。
- minSdk 30 / targetSdk 36 / compileSdk 37 (依存ライブラリが compileSdk 37 以上を要求するため)。
- デバッグ・計測は XIG05 のみ (AGENTS.md 参照)。

## 2. 省電力の原則

1. **描画しない時間を最大化する**: 表示中のコメントが 0 件なら描画ループを完全に止める。
2. **フレームレートを上限で抑える**: 電力プリセットで決めた fps (初期バランスは 72fps 以下の最大の選択肢。120Hz なら 60fps) を `Surface.setFrameRate` 等で OS に伝え、120Hz 駆動を避ける。fps は画面のリフレッシュレートを整数で割った値だけを使い、フレーム間隔を一定にする。
3. **1 フレームの仕事を最小にする**: コメントは到着時に 1 回だけビットマップ化する。毎フレームは位置を計算してテクスチャを置くだけ。毎フレームのテキストレイアウト、メモリ確保、リストコピーは禁止。
4. **合成コストを下げる**: オーバーレイウィンドウの高さを表示範囲に合わせて縮める。
5. **UI スレッドを使わない**: 受信・配置計算・描画はワーカースレッドで行う。

## 3. モジュール構成

```
:app            Android アプリ。設定画面とチャンネル検索 (Jetpack Compose)、権限取得、サービスの起動
:overlay        Android ライブラリ。前面サービス、オーバーレイウィンドウ、コメントのビットマップ化、描画
:twitch         純 Kotlin (JVM)。チャット受信 (IRC over WebSocket)、IRC パーサ、チャンネル検索 (GQL)
:danmaku-core   純 Kotlin (JVM)。コメント配置計算、アクティブコメント管理
```

- `:twitch` と `:danmaku-core` は Android に依存しない。JVM の単体テストで検証する。
- 依存ライブラリは最小限にする: OkHttp (WebSocket/HTTP)、kotlinx.coroutines、kotlinx.serialization (JSON)、AndroidX (Compose, DataStore)。

### データの流れとスレッド

```
[OkHttp WS スレッド] IRC 行 → パース → ChatMessage
        │
        ▼
[ラスタライズ用ワーカー (1 本)] テキストとエモートを Bitmap にし、幅と高さを確定
        │  (Handler / キュー)
        ▼
[描画スレッド (HandlerThread + Choreographer)]
    配置計算 (danmaku-core) → アクティブコメントに登録 → 毎 vsync で位置を計算して描画
    アクティブが 0 件になったら 1 回クリアしてループ停止
```

- 配置計算の状態は描画スレッドだけが所有する。ロック不要。

## 4. Twitch チャット受信 (:twitch)

- 接続先: `wss://irc-ws.chat.twitch.tv:443`
- 匿名ログイン:
  ```
  CAP REQ :twitch.tv/tags twitch.tv/commands
  PASS SCHMOOPIIE
  NICK justinfan<ランダムな数字>
  JOIN #<channel_login (小文字)>
  ```
- 処理するコマンド:
  - `PRIVMSG`: コメントとして流す。
  - `PING`: `PONG` をすぐ返す。
  - `RECONNECT`: 再接続する。
  - それ以外 (`CLEARCHAT`、`CLEARMSG`、`USERNOTICE` など) は当面無視する。
- 1 つの WebSocket フレームに複数行 (`\r\n` 区切り) が入ることがある。
- IRCv3 タグをパースする。`emotes` タグの書式: `emotes=25:0-4,12-16/1902:6-10`。
  - **位置は Unicode コードポイント単位** (UTF-16 の char 単位ではない)。絵文字を含む文で位置がずれないよう注意する。
  - タグ値のエスケープ (`\s`→空白、`\:`→`;`、`\\`→`\`、`\r`、`\n`) を戻す。
- 受信モデル: `ChatMessage(id: String, text: String, emotes: List<EmoteRange>)`。`EmoteRange(id, start, endInclusive)` (コードポイント単位)。
- 再接続: 指数バックオフ (1, 2, 4 … 最大 60 秒、ジッタあり)。
- エモート画像: `https://static-cdn.jtvnw.net/emoticons/v2/{id}/default/dark/{1.0|2.0|3.0}`。画像の取得とキャッシュは `:overlay` で行う。

## 5. チャンネル検索 (:twitch)

非公式の Twitch GQL を使う (ログイン不要)。公式 API ではないため、予告なく使えなくなる可能性がある。

- `ChannelSearch` インターフェースを用意し、GQL 実装を標準にする。将来、公式 Helix API の実装に差し替えられるようにする。
- リクエスト:
  - `POST https://gql.twitch.tv/gql`
  - ヘッダ: `Client-ID: kimne78kx3ncx6brgo4mv6wki5h1ko`、`Content-Type: application/json`
  - ボディ:
    ```json
    [{
      "operationName": "SearchResultsPage_SearchResults",
      "variables": {"userQuery": "<入力>", "platform": "web"},
      "query": "query SearchResultsPage_SearchResults($userQuery: String!, $platform: String!) { searchFor(userQuery: $userQuery, platform: $platform) { channels { edges { item { ... on User { id login displayName profileImageURL(width: 70) stream { id type viewersCount title game { displayName } } } } } } } }"
    }]
    ```
- レスポンス: `[0].data.searchFor.channels.edges[].item`。`stream` が null なら配信していない。`errors` を含む場合は失敗として扱う。
- 並び順: 配信中 (視聴者数の降順) → 配信していないチャンネル (API の順)。
- 呼び出しは入力が 300ms 止まったときだけ行う。定期的な問い合わせはしない。
- 検索に失敗したときは、エラーを表示し、チャンネル名の直接入力で開始できるようにする。最近見たチャンネルの履歴を保存して表示する。

## 6. コメント配置計算 (:danmaku-core)

方針: **重なってもよいが、なるべく重ならない**。縦位置は連続的に扱う (固定の段にはしない)。

### 記号
- `W`: 表示領域の幅 (px)
- `H`: 表示領域の高さ (px) = 画面高さ × 表示範囲 %
- `D`: 流れる時間 (秒)
- コメント i: 開始時刻 `t_i`、幅 `w_i`、高さ `h_i`、縦位置 `y_i` (上端)
- 速さ `v_i = (W + w_i) / D`
- 左端の x 座標 `x_i(t) = W − v_i·(t − t_i)`
- 終了時刻 `e_i = t_i + D` (この時刻に右端が x=0 に達する)

### 2 つのコメントが横方向に重なる時間
新しいコメント B (開始 `t_B` = 現在時刻) と既存のコメント A について:

- `d(t) = x_B(t) − x_A(t) = (v_A − v_B)·t + (v_B·t_B − v_A·t_A)` (t の一次式)
- 横方向に重なる条件は `−w_B < d(t) < w_A`
- この条件を満たす t の区間を解析的に求め、`[t_B, min(e_A, e_B)]` と交差させる。その長さを `T_AB` (秒) とする。
- `v_A = v_B` のときは `d` が定数なので、条件を満たせば区間全体、満たさなければ 0。

### コスト
候補の縦位置 y について:

```
cost(y) = Σ_A (T_AB / D) × (縦の重なり量(A, [y, y+h_B]) / h_B)
```

- 候補 y は `0, h_B/4, 2·h_B/4, …` のうち `y + h_B ≤ H` を満たすもの。
- コストが最小の候補を選ぶ。同点 (ε 以内) なら最も上 (y が小さい方)。
- 上から順に調べ、コスト 0 の候補が見つかったらそこで打ち切ってよい。
- すべての候補でコストが正でも、最小の場所に重ねて置く。

### 規模が大きくなっても重くしない工夫
- **空間インデックス**: 縦方向を固定高さ (例: 8px) のビンに分け、各ビンにそのビンと重なるアクティブコメントを登録する。候補 y のコスト計算では、[y, y+h_B] に重なるビンのコメントだけを調べる。同じコメントを二重に数えないよう、世代番号で除外する。
- **期限切れの除去**: 終了時刻 `e_i` の最小ヒープで管理する。コメント到着時と描画フレームごとに、期限切れのものをまとめて取り除く。コメントごとのタイマーは使わない。
- **メモリ**: 最大同時表示数を容量とする固定長の配列 (列ごとに配列を分ける Structure of Arrays) と空きスロットのリストを使う。定常状態でメモリ確保をしない。
- **最大同時表示数に達しているとき**: **到着したコメントを捨てる** (流れているコメントは消さない)。
- 単体テストで、正しさに加えて性能 (300 件アクティブで 1 件の配置が十分速いこと) を確認する。

### API の目安
```kotlin
class DanmakuField(capacity: Int, config: FieldConfig) {
    fun place(nowSec: Double, width: Float, height: Float): Int?   // 置いたスロット番号。捨てたら null
    fun evictExpired(nowSec: Double)
    fun forEachActive(nowSec: Double, action: (slot: Int, x: Float, y: Float) -> Unit)
    fun updateConfig(config: FieldConfig)  // W, H, D。変更後に配置するコメントから反映
}
```

## 7. オーバーレイと描画 (:overlay)

### ウィンドウ
- 通常モードは `TYPE_APPLICATION_OVERLAY`。
- フラグ: `FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN`。`PixelFormat.TRANSLUCENT`。互換モードでもフラグは同じ。
- **通常モードでは `alpha` を `InputManager.getMaximumObscuringOpacityForTouch()` 以下 (通常 0.8) にする**。Android 12 以降はこれを超えると下のアプリにタッチが届かない。
- 幅は画面幅、高さは画面高さ × 表示範囲 %、`Gravity.TOP`。カメラの切り欠き領域にも描く (`LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS`)。
- 画面回転を検知したら W と H を更新する。

#### タッチ透過と互換モード (アクセシビリティ)
- 通常の `TYPE_APPLICATION_OVERLAY` は信頼されないオーバーレイとして扱われる。Android 12 以降、上に不透明なウィンドウがあるタッチには `FLAG_WINDOW_IS_OBSCURED` が付き、GitHub や銀行アプリなど `filterTouchesWhenObscured` を使うアプリはタップを破棄する。また `alpha` が入力遮蔽上限 (通常 0.8) を超えると下のアプリにタッチが届かなくなる。
- オプションの互換モードでは、`:overlay` の `OverlayAccessibilityService` (AccessibilityService) の Context から `TYPE_ACCESSIBILITY_OVERLAY` のウィンドウを追加する。アクセシビリティオーバーレイは信頼されたオーバーレイなので、`FLAG_WINDOW_IS_OBSCURED` が付かず、`alpha` の上限も適用されない (設定値どおり最大 100%)。フラグ (`FLAG_NOT_TOUCHABLE` など) は通常モードと同じで、描画・フレームレート・present ペーシング・プリセットは共通。
- サービスはできる限り受け身にする: `canRetrieveWindowContent="false"`、ジェスチャー・キーイベントフィルタ・タッチ探索なし、画面の内容は読まない。イベント種別 0 は設定 XML に書けない (AAPT が拒否する) ため、最も発生しない `typeAnnouncement` だけを購読し、`onAccessibilityEvent` は何もしない。ポーリングや wake lock は持たない。
- サービスの接続状態はプロセス内のホルダー (`StateFlow`) で共有する。`OverlayService` がこれを監視し、接続時はアクセシビリティサービスの Context で `TYPE_ACCESSIBILITY_OVERLAY`、切断時は通常の `TYPE_APPLICATION_OVERLAY` にする。表示中に切り替わった場合は旧ウィンドウを隠して新ウィンドウを追加し直し、エンジンとレンダラは維持して View / Surface を付け替える (GL は `surfaceDestroyed` → `surfaceCreated` で既存のウィンドウ再作成経路と同じく EGL window surface を作り直す)。
- 通常モードは従来どおりオーバーレイ権限 (`SYSTEM_ALERT_WINDOW`) が必要。既存の権限取得フローは変えない。アクセシビリティモード自体はオーバーレイ権限を使わない。
- 初回説明: オーバーレイ権限が新たに許可されてアプリに戻ったとき、または既存ユーザー (権限がすでに許可済みで機能追加後に初めてオーバーレイを開始するとき) に、日本語の説明を 1 回だけ出す。DataStore の `accessibility_prompt_shown` に記録し、自動では二度出さない。説明では、一部アプリでタップが効かなくなること、有効にすると普通にタップできること、画面の読み取り・操作はしないこと、銀行アプリの警告、使わなくてもよいことを短く伝える (Android が有効化時に出す警告の予告はしない)。Android 13 以降でストア以外からインストールされたアプリでは、制限付き設定の許可が必要なことを短く伝え、許可の方法は Google 公式ヘルプ (https://support.google.com/android/answer/12623953?hl=ja) へのリンクで案内する (手順をアプリ内に書かない。OS の版やメーカーで画面が違い、文言が古くなりやすいため)。インストーラは `PackageManager.getInstallSourceInfo` で判定し、不明な場合は案内を出す。
- 設定画面に「タップを確実に通す (アクセシビリティ)」を置き、`AccessibilityManager.getEnabledAccessibilityServiceList` で判定した ON / OFF を再開時に更新する。ボタンから同じ説明を開き、システムのアクセシビリティ設定へ導く。アプリからサービスの ON / OFF は切り替えられない。
- トレードオフ: 有効にすると Android が「端末のすべての操作を監視・制御できる」といった標準の強い警告を表示する。銀行・決済アプリがアクセシビリティサービス使用中に警告を出すことがある。アプリ自身は画面内容を読まず操作もしないが、ユーザーがシステム設定で明示的に有効化する必要がある。無効なら従来と完全に同じ動作になる。

### 前面サービス
- `foregroundServiceType="specialUse"`。用途の説明を `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` に書く。
- 権限: `SYSTEM_ALERT_WINDOW`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`、`POST_NOTIFICATIONS`、`INTERNET`。アクセシビリティサービスは `BIND_ACCESSIBILITY_SERVICE` で保護し、`accessibility-service` の設定 XML を宣言する。
- 通知に「一時停止/再開」と「停止」のアクションを置く。
- 画面が消えたら描画を止める (受信は続ける)。

### コメントのビットマップ化
- 1 行。設定の文字色で塗り、設定の縁取り色で縁取る (初期値は白い文字に黒い縁取り。縁取りを `Paint.Style.STROKE` で描いてから塗りを描く)。
- エモートは文字の高さ (×1.2) に合わせてインラインに置く。ただし文字のビットマップには描き込まず、透明な場所 (プレースホルダー) を空け、「どのエモートを、どこに、どの大きさで」の一覧 (`EmotePlacement`) を別に返す。エモートだけのコメントは文字のビットマップを作らない。
- エモート画像はメモリとディスクにキャッシュする。未取得なら最大 300ms 待ち、間に合わなければエモート名を文字で描く。解像度 (1.0 / 2.0 / 3.0) は描く高さ以上で最小のものを選ぶ。
- コメントの幅と高さ (`RasterizedComment.width/height`) が、配置計算の w と h になる。

### 描画方式
`CommentRenderer` インターフェースの裏に 2 つの実装がある。XIG05 での消費電力計測の結果、既定の描画方式は GL 版で、Canvas 版は比較用に残している。

- **A. OpenGL ES 3 (既定)**
  - 描画先はオーバーレイウィンドウ自身の Surface。専用の `Dialog` のウィンドウを作り、`Window.takeSurface` で受け取った Surface に描画スレッドの EGL コンテキストで描く。SurfaceView は別レイヤーの入力ウィンドウを作り、タッチの透過と不透明度の合成に影響するため使わない。通常モードと互換モードの切り替え時も同じ Dialog の再作成経路を使い、Surface の破棄・再作成に追従する。
  - **描画命令をまとめる** (1 フレームの GL 呼び出しをコメント数に依存させない)。
    - コメントアトラス: 文字のビットマップは大きなテクスチャ (ページ) に棚詰めで置く。ページに入らない長いコメントだけ専用テクスチャ。
    - エモートアトラス: エモート画像はキー (ID と解像度) ごとに 1 回だけ固定マスのアトラスに置き、同じエモートを使い回す。表示中のコメントが参照しているものは消さない (参照数)。追い出しは参照 0 のものから LRU。
    - インスタンス描画: コメントとエモートを 1 インスタンス = 四角形 1 つとして、テクスチャごとに `glDrawArraysInstanced` 1 回で描く。
    - 動きの計算は頂点シェーダ: インスタンスには配置時刻・開始 x・速さ・y (エモートはコメント内のずれも) を追加時に 1 回だけ書く。毎フレーム渡すのは現在時刻の uniform 1 つ。float の精度落ちを避けるため、時刻は基準時刻からの差にし、基準が古くなったら全インスタンスを書き直す。
  - `Surface.setFrameRate(解決後の fps, FRAME_RATE_COMPATIBILITY_DEFAULT)` を呼ぶ。描画スレッドの Handler で次に表示する vsync の手前に 1 回だけ起きて描き、`EGL_ANDROID_presentation_time` で表示時刻を指定する (present ペーシング)。目標間隔は、現在の vsync 周期を整数倍に丸めて求める。EGL 拡張が使えない場合や Canvas 版では Choreographer のフレームコールバックにフォールバックする。
- **B. ハードウェアアクセラレーションの Canvas (比較用の基準)**
  - 自作の View の `onDraw` で `drawBitmap` を並べる。x は `CommentMotion` から自分で計算し、エモートは共有のエモート画像を拡大縮小して描く。アクティブなコメントがあるときだけ `postInvalidateOnAnimation` する。
  - `View.setRequestedFrameRate` (API 35 以降) で fps を伝える。
- 共通: アクティブなコメントが 0 件になったら描画を止める。

### 計測用の擬似コメント (デバッグ・benchmark ビルドのみ)
ネットワークを使わず、指定したレート (1 / 10 / 30 件毎秒) と長さの分布で擬似コメントを生成するモードを用意する。

## 8. 消費電力の計測 (XIG05)

- USB を抜き、ワイヤレス adb で操作する。画面の明るさは固定する。
- 測る条件:
  - アプリなし (ベースライン)
  - オーバーレイ表示中でコメント 0 件
  - 擬似コメント 1 / 10 / 30 件毎秒
- 測る場面: ホーム画面の上、Twitch アプリで動画を再生している上。
- 各条件で 2 分慣らしてから 10 分測る。
- 記録するもの:
  - Perfetto: `android.power` (電池の電流と残量、`battery_poll_ms: 1000`)、`linux.process_stats`、`linux.sys_stats` (CPU)
  - `dumpsys gfxinfo <package> framestats`
  - `dumpsys SurfaceFlinger` (オーバーレイによって GPU 合成 (CLIENT) に切り替わっていないか)
- 計測手順と集計はスクリプト化する。

## 9. リリース (GitHub Actions)

- PR と push: ビルドと単体テストを実行する。
- `v*` タグを push したとき: 署名済みの release APK をビルドし、GitHub Release に添付する。
- 署名に使う Secrets: `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` (キーストアの作成と登録はリポジトリのオーナーが行う)。

## 10. 実装の段階

| 段階 | 内容 | 依存 |
| --- | --- | --- |
| P0 | Gradle プロジェクトの土台 (4 モジュール、ビルドが通るところまで) | — |
| P1 | `:twitch` チャット受信と IRC パーサ | P0 |
| P2 | `:danmaku-core` 配置計算 | P0 |
| P3 | `:overlay` サービスとウィンドウの土台、権限の取得 | P0 |
| P4 | ビットマップ化、描画 A と B、擬似コメント | P2, P3 |
| P5 | 消費電力の計測と描画方式の決定 | P4 |
| P6 | `:app` チャンネル検索、設定画面、エモート | P1, P4 |
| P7 | 実配信での長時間試験、仕上げ | P5, P6 |
| P8 | GitHub Actions (CI とリリース) | P0 |

P1、P2、P3 は互いに独立しているので並列で進められる。

## 11. モジュール間の契約

並列開発でぶつからないよう、モジュール間の型とインターフェースを先に固定している。変更するときは親 (オーケストレーター) が行う。

- `:twitch` `chat/ChatModels.kt`、`chat/ChatClient.kt`: 受信したコメントの型、受信クライアントのインターフェース
- `:twitch` `search/ChannelSearch.kt`: チャンネル検索のインターフェースと結果の型
- `:overlay` `OverlaySettings.kt`、`PowerPresets.kt`、`FrameRateOptions.kt`、`OverlaySettingsStore.kt`: 設定の型 (電力プリセット・カスタム値・divisor ベースのフレームレート)、設定とハードウェアリフレッシュレートから解決する純粋な計算、保存先 (DataStore)
- `:overlay` `OverlayController.kt`: アプリからオーバーレイを起動・停止する入口、権限の補助関数
- `:overlay` `render/CommentRenderer.kt`: 描画の実装 (GL / Canvas) が満たすインターフェースと、コメントの動き (`CommentMotion`)。位置は renderer が毎フレーム自分で計算する。スレッドの約束は KDoc
- `:overlay` `render/CommentRasterizer.kt`: コメントのビットマップ化のインターフェース、見た目 (`CommentStyle`)、結果 (`RasterizedComment`、`EmotePlacement`)
- `:danmaku-core` `DanmakuField` の `startSecOf` / `startXOf` / `speedOf` / `yOf`: 配置済みコメントの動きの取り出し
