# hagemashi

Kotlin / Jetpack Compose の単一Activityアプリです。このブランチは実データでの手動生成に、生成済み回答の検証通知と保存済み詳細画面を追加した検証版です。
Android 8.0（API 26）以上に対応し、Android Studioは不要です。

## プライバシーポリシー

[6言語のポリシー本文](docs/privacy.html)と[実装との照合・公式資料・GitHub Pages設定・Android確認手順](docs/privacy-policy-review.md)。公開予定URLは `https://yosikou.github.io/hagemashi/privacy.html` です。設定、OpenAI送信同意、Health Connectの説明画面から同じページを開きます。Pagesの有効化・公開・PRのマージは利用者の確認後に行います。公開用問い合わせ先は `yosikou.createapp@gmail.com` です。

## Google Playクローズドテスト用AAB

[アップロード鍵の登録、署名済みAAB、現行API要件、Androidだけの提出・移行手順](docs/play-closed-test-aab.md)。packageはcom.yosikou.hagemashi、初回提出はversionCode2／1.0.1、targetSdk36、テスト広告です。専用アップロード鍵を登録してから Play signed AAB の成功した Artifact を取得します。診断APK署名とは区別し、Playへのアップロード・配信は利用者が行います。

リポジトリの所有者は、署名ワークフローの変更をマージする前か、マージ直後に次の順で移行します。未作成の Environment をワークフローが参照すると、GitHub はブランチ制限のない Environment を自動作成します。リポジトリ secret は削除するまで Environment 外のワークフローからも参照できます。[GitHub の Environment 設定](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments)

1. **Settings → Environments** で `release` を作成し、デプロイを許可するブランチを `main` と `release/*` に制限します。GitHub の `*` は `/` をまたがないため、より深い階層を使う場合は `release/*/*` など必要な深さだけ追加します。必要に応じて承認者を設定します。
2. 既存のアップロード鍵の復旧用ファイルを使い、`release` Environment の secret `HAGEMASHI_UPLOAD_SIGNING_BUNDLE` に同じ鍵を登録します。
3. 登録時に表示された公開証明書の SHA-256 を、Play Console の **アプリの完全性 → アップロード鍵の証明書**に表示される SHA-256 と照合します。
4. 一致を確認してから、リポジトリ側の secret `HAGEMASHI_UPLOAD_SIGNING_BUNDLE` を削除します。

## AdMobのビルド設定

[公開用ID・テストAAB・UMP・作成／確認手順](docs/admob-release-config.md)。debug／diagnosticは常にテスト広告。releaseも既定はテスト広告で、`-Phagemashi.releaseAds=production` を明示したreleaseだけ本番IDを使います。`off` はSDKなしです。本番では広告の可否をUMPで確認し、OpenAIの同意は流用しません。公開・本番配信開始は行いません。

[先行PRのテストバナー仕様](docs/admob-test-banner.md)の表示処理を共通化しています。

## OpenAIへのデータ送信同意

[同意・送信直前の制御・更新と復元・Android試験](docs/openai-data-consent.md)。設定の初回表示で説明し、明示的な同意後だけ手動・朝夜の生成を許可します。手動のデータ確認は任意です。更新・復元では自動生成をオフにし、同意と有効状態をバックアップから引き継ぎません。

## 機種変更用バックアップ

[暗号化形式・原子的な復元・Google DriveでのAndroid試験](docs/backup-restore.md)。設定→バックアップと復元で、設定と任意の履歴をパスフレーズで暗号化して移せます。認証・OS権限・実行待ち予約は移さず、復元後は明示的に再開するまで朝夜予約を停止します。

## 人格1人の共有

[JSONの形式・制限・Android試験](docs/persona-sharing.md)。設定→人格から1人の名前とプロンプトを標準ファイル選択画面で保存・読み込みできます。取り込みは全文確認後に新しいカスタム人格として追加し、選択や既存人格を上書きしません。

## 言語

[6言語の切替・初期人格の移行・Android試験](docs/app-languages.md)。設定→言語で端末に従う（初期値）か、日本語・英語・フランス語・ドイツ語・ヒンディー語・簡体字中国語を選びます。未対応の端末言語は英語へフォールバックし、体重単位とは独立して保存します。

## 体重の単位

[kg／lbの換算・保存精度・Android確認手順](docs/weight-units.md)。設定→体重の単位で選択し、保存はkgのまま維持します。

## 当日中の繰り返し検証

[予約ごとの再試験・保存と通知の結果](docs/reservation-repeat-tests.md)。時刻を変更して再予約すると、同じ日・同じ朝夜枠でも新しい回答を生成できます。同じ予約の再試行では保存済み回答を再利用します。従来の「当日処理済み」だけの記録では通常予約を止めません。

## 朝夜のAI自動生成（検証）

[公式条件の確認範囲・実装・Android試験](docs/scheduled-ai-generation.md)。設定→通知で明示的に有効化すると、各有効枠で新しい回答を生成・保存して通知します。初期はオフで、既存の保存済み回答の予約検証を維持します。Androidの無操作反復利用に固有のSIWC条件と、実機の背景通信・スワイプ終了後の到着は未確認です。APIのbackground機能は使いません。詳細の見出しは通知と同じ短文です。

## スワイプ終了後の予約診断

[コード調査結果・永続診断・Android再試験](docs/reservation-swipe-diagnostics.md)。ホームで離れた場合の到着とスワイプ終了後の未到着がユーザー実機で報告されています。原因は未確定です。設定→診断→予約通知の診断で、予約API・Receiver・通知APIの到達点を再起動後も確認できます。追加AI送信はありません。新しい診断版の実機試験は未実施です。

## 朝夜の予約通知検証

[朝夜2枠・期限切れ案内・Android試験](docs/morning-evening-reservations.md)。保存済み回答だけを使い、追加AI送信はしません。日付＋枠で重複を防ぎ、期限切れは通常配信を止めて案内を1日1回・合計3回までに制限します。設定済み・予約状態・自動生成無効を区別します。実機動作は未確認です。

## 測定値の表と履歴

[UI・履歴・朝夜入力比較の仕様とAndroid試験](docs/ui-history-tables.md)。小数キーボードとカレンダー、生成時の表、20件単位の履歴と削除に対応します。旧設定・回答を引き継ぎ、削除済み通知はその旨を案内します。朝夜比較は送信しないプレビューで、手動生成は時刻にかかわらず振り返り用です。このUI版は予約設定の保存だけで、予約到着は別PRです。実機動作は未確認です。

## ホーム・設定

[ホーム、目標、エージェント、人格、移行と実機手順](docs/home-settings.md)。設定を端末内へ暗号化保存し、生成時の人格名を回答に残します。モデルが利用不可でも自動変更しません。このUI版単独では通知設定の保存だけで、予約配信は有効になりません。UI実機動作は未確認です。

## 励ましの検証通知と回答詳細

[通知・暗号化保存・回答ごとの詳細とAndroid実機手順](docs/encouragement-notification-details.md)を参照してください。通常の手動生成では通知しません。詳細画面の「通知を試す」だけが生成済み回答の安全な短文を通知し、AIへの追加送信はありません。タップすると保存した該当回答の全文・生成日時・使用データを開きます。通知・保存・詳細の実機動作は未確認です。履歴一覧・削除・毎日の無操作生成は後続タスクです。

## 実データによる手動生成

[送信前確認・30日／7日の読み取り・欠損・Android実機手順](docs/health-manual-generation.md)を参照してください。読み取りPR #5の最新先端から分岐した依存PRで、どちらも未マージです。目標体重と既定人格、取得した健康値を確認して送信すると回答本文を表示します。過去の回答は送信しません。実データ手動生成と回答表示はユーザーから実機成功の報告を受けています。今回、回答と使用データを詳細用に暗号化保存します。通常生成では通知せず、人格編集・自動生成はありません。

## Health Connectの読み取り検証

[体重・体脂肪率・歩数の読み取り仕様、arboleaf到着確認、Androidだけの試験手順](docs/health-connect-read-spike.md)を参照してください。読み取り検証画面からは送信しません。ユーザーから実データ取得成功の報告を受けています。別の「実データで手動生成」画面では、プレビューを確認して送信した内容だけをChatGPTへ送ります。読み取り画面からの書き込み・通知・保存はありません。生成済みの回答と使用データは、上記の詳細表示用に保存します。

## ChatGPT接続の技術調査

[PR #4の実機受け入れ結果](docs/chatgpt-device-acceptance.md)：ブラウザから戻る認証、モデル一覧・固定プロンプトの回答表示、アプリを閉じて開いた後の再ログインなしの回答取得、接続解除後の生成禁止をユーザーが確認済みです。この3点の再試験は不要です。

[生成JSON・ストリーム仕様の照合、修正、安全な生成診断と合格条件](docs/generation-stream-check.md)。HTTP200だけを成功とせず、完了イベントとアプリ画面の回答本文まで確認しました。

[ブラウザ認証後にタブを閉じてアプリへ戻り、接続を完了する手順](docs/login-return-fix.md)を標準として採用しています。ユーザー実機でサインイン、モデル一覧取得、接続解除が成功しました。

[認証不要の通信診断・継続署名・別IDでの併存試験](docs/network-probe-test.md)を追加しています。診断APKは `hagemashi-diagnostic-apk`、アプリ名は「hagemashi 診断」です。Secret未設定時はAPKを配布しません。

[例外クラスと認証前・callback後・復帰時のDNS比較](docs/dns-cause-comparison.md)を追加しています。通常認証とは分けた診断用操作で、原因は未確定です。

[認可コード交換のDNS失敗：ホスト照合・Android確認手順](docs/android-dns-check.md)を追加しました。原因は未確定で、DNS変更や固定IPへの接続は行いません。

[公式仕様の調査結果・適用上の未確認事項・実機試験計画](docs/chatgpt-connection-spike.md)を参照してください。
初回調査後、ユーザーの指示で手動サインイン・保護された接続情報保存・固定ダミーデータ生成・接続解除に限定した検証版を実装しました。
[検証版の仕様・APK取得方法・Android実機テスト手順](docs/manual-chatgpt-test.md)を参照してください。
上記の認証・生成操作はユーザー実機で確認済みですが、トークン更新・サーバー側失効・Androidへの正式適用は未確認です。定期生成・通知は含みません。

2026-11-02の実機報告を受け、callback後の処理段階・通信分類・HTTP状態・保存状態を表示する診断を追加しています。
元の失敗原因と修正版の実機動作は、[診断の再試験手順](docs/manual-chatgpt-test.md)で確認します。機密情報やレスポンス本文は診断に含めません。

MIT採用後の[SIWC適用条件の整理](docs/siwc-applicability-after-mit.md)も参照してください。
MITの採用だけで、SIWCの利用条件やAndroid対応を満たしたとは判断していません。

## ライセンス

hagemashiの独自コード・ドキュメントは [MIT License](LICENSE) で提供します。
既存のGradle Wrapperなどの第三者コード・依存ライブラリには、それぞれのライセンスが適用されます。
`gradlew` と `gradlew.bat` の既存の著作権表示・Apache-2.0表記は保持しています。

## Android端末だけで開発する

1. Android端末のブラウザでGitHubを開き、作業ブランチを作成します。
2. GitHubのファイル編集機能、またはChatGPT Work + Codexで変更し、Pull Requestを作成します。
3. PRの「Android debug APK」チェックが成功したら、そのActions実行を開きます。
4. ログインした状態で実行画面下部のArtifactsから `hagemashi-debug-apk` をダウンロードします。
5. ZIPを展開して `app-debug.apk` を開きます。必要に応じてブラウザやファイル管理アプリの「不明なアプリのインストール」を許可します。

main取り込み後はActions → Android debug APK → Run workflowからブランチを選んで手動実行もできます。
PR作成時・PR更新時と各ブランチへのpushでも自動実行します。継続署名鍵を使うAPKはPRとmainへのpushで生成されます。同じリポジトリからのPRなど、署名鍵が利用できる実行でArtifactを取得してください。その他のブランチへのpushと手動実行はチェックとビルド用です。Actionsが無効な場合はリポジトリ設定で有効にしてください。
Artifactsは14日間保持します。期限切れの場合は再実行してください。

ビルドはGitHubのLinuxランナーで行うため、Android端末にJDK・SDKを入れる必要はありません。
CIはUbuntu 24.04ランナーに導入済みのAndroid SDKを利用します。
CIで配布するAPKは所有者が登録するActions Secretの同じ診断署名鍵を継続利用します。配布用のリリース鍵ではありません。過去の自動生成鍵で署名した通常版へは上書きできないため、既存版を削除せず、別applicationIdの診断版を併存させてください。鍵の再生成は更新不能につながるため行わず、[鍵の準備と試験手順](docs/network-probe-test.md)を参照してください。

## 採用バージョンと互換性

バックアップにはAPI26以上の [PBKDF2WithHmacSHA256](https://developer.android.com/reference/javax/crypto/SecretKeyFactory) とAES/GCM、[Files.moveのATOMIC_MOVE](https://developer.android.com/reference/java/nio/file/Files#move(java.nio.file.Path,%20java.nio.file.Path,%20java.nio.file.CopyOption...)) を使用します。Android標準のStorage Access FrameworkからDrive等を選び、Google SDKや追加の権限・依存・ツールチェーン更新はありません。

通知はAPI26以上の標準NotificationChannelと、API33以上のPOST_NOTIFICATIONSを使用します。通知・暗号化保存のための新しいライブラリ依存やツールチェーン更新はありません。

| ツール・設定 | バージョン |
| --- | --- |
| JDK / Java・Kotlin JVMターゲット | 17 |
| Gradle Wrapper | 8.11.1 |
| Android Gradle Plugin（AGP） | 8.10.1 |
| Kotlin / Compose compiler Gradle plugin | 2.2.21 |
| Compose BOM | 2025.04.01 |
| Activity Compose | 1.10.1 |
| compileSdk / targetSdk | 36 / 36 |
| minSdk | 26 |
| Android SDK Build Tools | 35.0.0 |
| Health Connect Client | 1.1.0 |
| Coroutine Android（直接宣言） | 1.7.3 |
| Google Mobile Ads SDK（広告有効ビルドのみ） | 25.5.0 |
| Google UMP（広告有効ビルドのみ） | 4.0.0 |

確認根拠:

- 2026-11-17に[Google Play公式の対象API要件](https://support.google.com/googleplay/android-developer/answer/11926878)を確認し、一般Androidの新規提出・更新に必要なtarget36を採用。compile36と既存ツールチェーンは維持し、[Android16の挙動変更](https://developer.android.com/about/versions/16/behavior-changes-16)を別途実機で確認します。releaseはR8／リソース縮小を有効化せず、6言語を保持するためAABの言語分割も無効にします。

- Google Mobile Ads SDKが間接的に要求する `androidx.fragment:fragment` 1.1.0は古いため、依存制約で1.8.9にする（2026-12-24、releaseビルドのエミュレーター（API 36）でテスト広告の表示を確認）。
- 広告有効ビルドで `com.google.android.gms:play-services-ads:25.5.0` を固定。[Google公式導入要件](https://developers.google.com/admob/android/quick-start)と[リリースノート](https://developers.google.com/admob/android/rel-notes)でminSdk24以上・compileSdk35以上を確認し、既存のminSdk26・compileSdk36を維持します。開発ビルドはGoogleデモIDを使います。公開向けの本番IDはrelease限定で明示選択します。UMP4.0.0は[公式要件API21以上](https://developers.google.com/admob/android/privacy)を確認し、既存minSdk26で使用します。ツールチェーンを更新せず、診断版のLintとAPKビルドをCIで検証します。

- [Health Connect導入要件](https://developer.android.com/health-and-fitness/health-connect/get-started)と1.1.0のAAR metadataによりcompileSdk36／AGP8.9.1以上が必要。AGP8.10は[API36まで対応](https://developer.android.com/build/releases/agp-8-10-0-release-notes)するため、既存AGP等を上げずcompileSdkだけ更新しました。クローズドテスト提出に向けtargetSdk36へ変更し、minSdk26は維持しています。Health Connectの実利用はAPI28以上と端末の提供状況に依存します。

- [Kotlin公式互換性表](https://github.com/JetBrains/kotlin-web-site/blob/52e6b6cafda7e0542d2166ea7fb62c990ede8a11/docs/topics/gradle/gradle-configure-project.md): Kotlin 2.2.20–2.2.21はGradle 7.6.3–8.14、AGP 7.3.1–8.11.1をサポートします。
- [AGP 8.10公式リリース情報](https://developer.android.com/build/releases/past-releases/agp-8-10-0-release-notes): Gradle 8.11.1・JDK 17に対応する系列です。公式配布のAGP 8.10.1 JAR内の `VersionCheckPlugin.GRADLE_MIN_VERSION` も8.11.1であることを確認しています。
- [AndroidのKotlin対応表](https://developer.android.com/build/kotlin-support): Kotlin 2.2に必要なAGP 8.10以上という条件も満たします。
- [Gradle 8.11.1の公式互換性情報](https://github.com/gradle/gradle/blob/v8.11.1/platforms/documentation/docs/src/docs/userguide/releases/compatibility.adoc): JDK 17で実行できます。
- [Kotlin公式Compose移行ガイド](https://github.com/JetBrains/kotlin-web-site/blob/52e6b6cafda7e0542d2166ea7fb62c990ede8a11/docs/topics/compose-compiler-migration-guide.md): Kotlin 2.0以降は同じバージョンのComposeコンパイラプラグインを使います。BOMはComposeライブラリを管理し、コンパイラのバージョンは管理しません。
- [Google MavenのCompose BOM定義](https://dl.google.com/dl/android/maven2/androidx/compose/compose-bom/2025.04.01/compose-bom-2025.04.01.pom)でComposeライブラリを揃えています。

## コマンドラインでビルドする

Linux / macOSではJDK 17とAndroid SDK Command-line Toolsを用意します。
SDKのライセンスに同意して、必要なパッケージを導入してください。
`JAVA_HOME` はJDK 17、`ANDROID_HOME` はSDKの実際の配置先に設定します。
SDKの `cmdline-tools/latest/bin` と `platform-tools` をPATHに追加します。

```sh
sdkmanager --licenses
sdkmanager "platform-tools" "platforms;android-35" "platforms;android-36" "build-tools;35.0.0"
./gradlew --no-daemon :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
./gradlew --no-daemon :app:testDebugUnitTest
```

Windowsでは `./gradlew` を `gradlew.bat` に置き換えます。
Gradle本体やKotlinコンパイラの別途インストールは不要です。WrapperがGradleを取得し、配布ZIPのSHA-256を検証します。
初回はGoogle Maven・Maven Central・Gradleの配布元へのネットワーク接続が必要です。

- アプリAPK: `app/build/outputs/apk/debug/app-debug.apk`
- UIテストAPK: `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`
- Lintレポート: `app/build/reports/lint-results-debug.html`

## テスト

CIはJVM単体テスト、Android Lint、アプリAPKとUIテストAPKのコンパイルを行います。エミュレーターは起動しません。
`MainActivityTest` は手動接続画面と未接続時の生成無効を確認します。`CredentialVaultTest` は実機での暗号化保存・改ざん拒否を確認します。
API 26以上のデバイスをADBで接続した環境で実行します。

```sh
adb devices
./gradlew :app:connectedDebugAndroidTest
```

UIテストAPKのビルド成功は、UIテストの実行成功を意味しません。
単体テスト用にJUnit 4.13.2とorg.json 20240303を固定しました。JVMテスト用でAPKへ追加する実行時依存ではありません。
システムバーとの重なりや外部ブラウザからの復帰、Keystoreの動作は実機でも確認してください。
