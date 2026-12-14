# ToeiPassNavigationAndroid (都営パスナビ / ToeiPassNavi)

都営交通（都営地下鉄・日暮里・舎人ライナー・都電荒川線・都営バス）の無料乗車券（乗車証）や Tokyo Subway Ticket、登録した定期券区間に対応し、無料区間（0円）＋JR・東京メトロ・私鉄を組み合わせた最安・最適ルートを検索できる Android ネイティブアプリ（`com.konju.toeipassnavi`）です。

## 主な機能
- **乗車券・定期券対応の経路・運賃計算**: 都営無料乗車券（都営0円）・Tokyo Subway Ticket・パスなしの3モード切替、および任意区間の定期券登録（区間外乗り越し分のみ加算）に対応
- **4パターンの比較表示**: 最安・最速・乗換少・標準（時間・運賃バランス）を同時比較し、都営バス ON/OFF・余裕乗換・出発/到着時刻指定に対応
- **5言語（UI ＋ 駅・路線・事業者データ）対応**: 日本語 (`ja`)・英語 (`en`)・簡体字中国語 (`zh-CN`)・繁体字中国語 (`zh-TW`)・韓国語 (`ko`) のアプリ内言語切替（`locales_config.xml`）、全34事業者・123路線・1,568駅の5言語表示＆多言語検索、および非日本語ロケール時の観光プリセット自動切替に対応
- **遅延投票機能（オプション）**: `DELAY_VOTE_API_BASE_URL` 設定時のみ有効化されるクラウドソース遅延報告表示・投票機能（4分間ローカルキャッシュ＋同一路線30分クールダウン、未設定時は無通信・非表示）
- **広告・アプリ内課金**: Google AdMob アダプティブバナー広告（Google UMP 同意管理対応）および Google Play Billing による広告非表示（買い切り / `toeipass_remove_ads`）

## 技術スタック
- **Kotlin** `2.1.21` + **Jetpack Compose (Material 3)** (`androidx.compose:compose-bom:2026.04.01`)
- **AGP** `8.13.2` / **Gradle** `8.13`
- **compileSdk / targetSdk** `37` / **minSdk** `26` (Android 8.0 以上)
- **同梱データ＋広告/課金 SDK**: `app/src/main/assets/transit-data.json`（1,568駅・1,996区間・123路線・34事業者）を同梱し、経路探索・運賃計算は端末内で完結します（アプリ内からの JSON 手動読み込み機能は廃止済み）。広告配信に **Google AdMob** (`play-services-ads:25.0.0`) / **UMP** (`user-messaging-platform:3.2.0`)、広告解除購入・復元に **Google Play Billing** (`billing-ktx:7.1.1`) を使用します。

## ビルド・テスト
```bash
./gradlew testDebugUnitTest assembleDebug
```
- `ADMOB_APP_ID` / `ADMOB_BANNER_AD_UNIT_ID` / `REMOVE_ADS_PRODUCT_ID` / `DELAY_VOTE_API_BASE_URL` は Gradle プロパティで上書き可能です（未指定時は Google 公式テスト用 AdMob ID・遅延投票本番 Workers URL `https://toei-navi-delay-vote.mind-map-worker.workers.dev` を使用）。

## データ出典・ライセンス
- 国土交通省「国土数値情報（鉄道データ N02）」を加工して作成（[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/deed.ja)）
- 公共交通オープンデータセンター（ODPT）

## 法的表記
- プライバシーポリシー: https://toei-pass-navi.web.app/privacypolicy.html
- 特定商取引法に基づく表記: https://toei-pass-navi.web.app/tokushoho.html
