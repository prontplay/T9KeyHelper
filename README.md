# T9 KeyHelper

**T9 KeyHelper** は、物理テンキー搭載 Android 端末向けの汎用ホットキー・メディア操作・ページスクロール補助アプリ（ユーザー補助サービス）です。

- **紹介・実機シミュレーターサイト（GitHub Pages）**: https://prontplay.github.io/T9KeyHelper/
- **最新リリース（APK ダウンロード）**: https://github.com/prontplay/T9KeyHelper/releases

---

## 主な特徴

### 1. ホームショートカット
- **`*` 長押し**：指定したアプリを起動（初期値: Apple Music）。`com.android.launcher3` 等のホームアプリ内蔵の標準 Music 起動を抑止しつつ単独起動できます。
- **`#` 長押し**：マナーモード（通常 ⇔ バイブレーション）を切替。切替時のバイブレーションに加え、トースト表示の ON/OFF も設定できます。

### 2. メディア操作（ホワイトリスト対応）
- 端末にインストール済みの主要メディアアプリ（Apple Music / Spotify / YouTube Music / YouTube / Amazon Music 等）を初回自動でチェック済みにします。
- 選択したアプリがフォアグラウンドにある間、以下を実行します：
  - **中央キー短押し**：再生 / 一時停止（再生状態に応じた `KEYCODE_MEDIA_PLAY` / `KEYCODE_MEDIA_PAUSE` を送信）
  - **左右キー短押し**：前の曲 / 次の曲（`KEYCODE_MEDIA_PREVIOUS` / `KEYCODE_MEDIA_NEXT`）
  - **左右キー長押し（リピートあり）**：巻き戻し / 早送り（シーク秒数はプルダウンで **1秒〜10秒** から選択可能・初期値 5秒）
- **Apple Music 専用挙動**：
  - ミニプレイヤー表示時は左右キーを通常フォーカス移動へスルーし、中央キー短押しでフルプレイヤー画面を開きます。
  - シークバーを解像度非依存の相対比率ドラッグ（200ms）で操作するフォールバックを内蔵（Apple Music が対象アプリに含まれているときのみ ON/OFF 設定を表示）。

### 3. ページスクロール（`1` / `3` キー）
- 対象アプリ（ホワイトリスト選択）で **`1` キー** を上スクロール（下方向スワイプ）、**`3` キー** を下スクロール（上方向スワイプ）に変換します。
- スクロール量は **15%〜80%**（5%刻み・初期値 45%）でスライダー調整可能です。

### 4. IME 表示中の自動パススルー
- ソフトキーボード（IME）表示中や編集可能な入力欄にフォーカスがある間は、すべてのカスタムホットキーを自動で一時停止し、通常の文字入力・確定・カーソル移動を優先します。

### 5. Material 3 フル画面設定・安定動作対策
- **4ステップ初期設定ウィザード**：ユーザー補助サービス → 通知へのアクセス → バッテリー最適化除外 → 動作確認をステップ形式で案内します（サービス稼働状況画面からいつでも再表示可能）。
- **フル画面カテゴリ遷移・即時自動保存**：ポップアップを使わない Material 3 ブルー基調のフル画面設定 UI。アプリ選択画面ではパッケージ名を隠して「アイコン＋アプリ名」のみを表示します。
- **詳細設定**：長押し判定時間調整（300〜1000ms・初期値 500ms）、JSON 形式での設定エクスポート／インポート（SAF 対応）、`<activity-alias>` によるランチャーアイコン非表示切替に対応しています。
- **Doze モード・タスククリア対策**：`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` によるバッテリー最適化除外の案内、全 UI アクティビティの `android:excludeFromRecents="true"`、`NotificationListenerService.requestRebind()` 強化によりバックグラウンド停止を抑止します。

### 6. プライバシー
- ネットワーク権限（`INTERNET`）を持たず、完全にオフラインで動作します。

---

## インストール

1. [Releases](https://github.com/prontplay/T9KeyHelper/releases) ページから最新の `T9KeyHelper-debug.apk` をダウンロードしてインストールします。
2. アプリ一覧から **T9 KeyHelper** を開くと、初回は **初期設定ウィザード** が起動します。
3. ウィザードの案内に沿って、以下を許可してください：
   - **ユーザー補助サービス**（物理キー検知・ジェスチャー実行に必要）
   - **通知へのアクセス**（メディア再生状態の取得・シーク位置取得に必要）
   - **バッテリー最適化の除外**（省電力機能による停止防止に推奨）

---

## ビルド方法

### 必要環境
- JDK 17 以上（動作確認済み：JDK 21）
- Android SDK（`compileSdk 35` / `buildToolsVersion 35.0.0` / `minSdk 24` / `targetSdk 34`）
- Gradle 8.8（または `./gradlew`）

### デバッグ APK のビルド
```bash
ANDROID_HOME=/path/to/android-sdk ./gradlew assembleDebug
```

ビルド成果物は以下に出力されます：
- `app/build/outputs/apk/debug/app-debug.apk`

---

## ライセンス

T9 KeyHelper は **Apache License, Version 2.0** のもとで公開されています。詳細は [`LICENSE`](LICENSE) をご覧ください。
