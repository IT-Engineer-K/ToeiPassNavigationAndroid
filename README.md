# ToeiPassNavigationAndroid (都営パスナビ / ToeiPassNavi)

都営交通（都営地下鉄・日暮里・舎人ライナー・都電荒川線・都営バス）の無料乗車券（乗車証）や登録した定期券区間に対応し、無料区間（0円）＋全国路線（JR・新幹線・東京メトロ・私鉄・第三セクター）を組み合わせた最安・最適ルートを検索できる Android ネイティブアプリ（`com.konju.toeipassnavi`）です。

## 主な機能
- **乗車券・定期券対応の経路・運賃計算**: 都営無料乗車券（都営0円）・パスなしの2モード切替、および任意区間の定期券登録（区間外乗り越し分のみ加算）に対応
- **多様複数ルート一覧＆並び替え表示**: 4基本モード（最安・最速・乗換少・標準）に加え中間ルート候補を含む最大8〜10件を縦型一覧表示し、料金順・時間順・乗換順のワンタップ並び替え、路線・乗換駅サマリ、タップ詳細展開、都営バス ON/OFF・余裕乗換・出発/到着時刻指定に対応
- **5言語（UI ＋ 駅・路線・事業者データ）対応**: 日本語 (`ja`)・英語 (`en`)・簡体字中国語 (`zh-CN`)・繁体字中国語 (`zh-TW`)・韓国語 (`ko`) のアプリ内言語切替（`locales_config.xml`）、全179事業者・595路線・9,043駅の5言語表示＆多言語検索、および非日本語ロケール時の観光プリセット自動切替に対応（関東主要路線は IC 運賃基準、地方私鉄・第三セクター等は標準距離制の概算運賃、新幹線は乗車券のみ・特急料金別、発着時刻・所要時間は標準目安）
- **遅延投票機能（オプション）**: `DELAY_VOTE_API_BASE_URL` 設定時のみ有効化されるクラウドソース遅延報告表示・投票機能（4分間ローカルキャッシュ＋同一路線30分クールダウン、未設定時は無通信・非表示）
- **広告・アプリ内課金**: Google AdMob アダプティブバナー広告（`android-admob-kit:0.3.0`：`:ads-core` / `:ads-compose` / `:ads-house` / `:ads-house-catalog`、Google UMP 同意管理・自社広告フォールバック対応）および Google Play Billing（`android-play-billing-kit:0.2.0`：`:billing-core` / `:billing-compose`）による広告非表示（買い切り / `toeipass_remove_ads`）

## 技術スタック
- **Kotlin** `2.1.21` + **Jetpack Compose (Material 3)** (`androidx.compose:compose-bom:2026.04.01`)
- **AGP** `8.13.2` / **Gradle** `8.13`
- **compileSdk / targetSdk** `37` / **minSdk** `26` (Android 8.0 以上)
- **同梱データ＋広告/課金 SDK**: `app/src/main/assets/transit-data.json`（9,043駅・10,109区間・595路線・179事業者）を同梱し、経路探索・運賃計算は端末内で完結します（アプリ内からの JSON 手動読み込み機能は廃止済み）。広告配信・同意管理・自社広告補完に **Google AdMob** (`play-services-ads:25.0.0`) ＋ **`android-admob-kit:0.3.0`**、広告解除購入・復元に **`android-play-billing-kit:0.2.0`** を使用します。

## ビルド・テスト
```bash
./gradlew testDebugUnitTest assembleDebug
```
- `ADMOB_APP_ID` / `ADMOB_BANNER_AD_UNIT_ID` / `REMOVE_ADS_PRODUCT_ID` / `DELAY_VOTE_API_BASE_URL` は Gradle プロパティで上書き可能です（未指定時は Google 公式テスト用 AdMob ID・遅延投票本番 Workers URL `https://toei-navi-delay-vote.mind-map-worker.workers.dev` を使用）。

## データ出典・ライセンス
- 国土交通省「国土数値情報（鉄道データ N02・行政区域データ N03）」を加工して作成（[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/deed.ja)）
- 公共交通オープンデータセンター（ODPT）API v4
- Wikidata（[CC0](https://creativecommons.org/publicdomain/zero/1.0/deed.ja)）および Janome（Apache-2.0）：全国駅名の読み・多言語表記補完
- 各鉄道事業者の普通運賃（関東主要事業者は IC 運賃基準、地方私鉄・第三セクター等は対キロ区間制概算）を基に算出しています。

## 法的表記
- プライバシーポリシー: https://toei-pass-navi.web.app/privacypolicy.html
- 特定商取引法に基づく表記: https://toei-pass-navi.web.app/tokushoho.html
