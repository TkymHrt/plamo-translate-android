# ビルドと実機確認

## ビルドに必要なもの

Windows Git Bashで `scripts/bootstrap.sh` を実行すると、Android API 36、Build Tools 36、NDK r29、CMake 3.31.12、Ninja 1.13.2、llama.cpp b13171を取得し、あらかじめ指定したハッシュと照合します。Arm KleidiAI v1.32.0はllama.cppが取得します。

開発環境を再利用するときは `RODIN_CACHE_DIR` を設定できます。依存関係はGitで管理しません。

デバッグ版は `bash scripts/build-apk.sh` でビルドします。配布用のAPKを作るときは `RELEASE=1`、`APK_KEYSTORE`、`APK_KEY_ALIAS`、`RODIN_APK_STORE_PASS` を安全に設定し、同じスクリプトを実行します。設定値や鍵をリポジトリに追加しないでください。配布用のビルドには実機テスト用のAPKは含まれません。

## Androidスモークテスト

公開版のv0.2.1ではPOCO X7 Pro（Android 17）で日英翻訳、訳文のコピーと他のアプリへの貼り付け、標準のファイル選択画面からの取り込み、不正なファイルの拒否を確認しました。翻訳中に画面を離れて戻る操作や途中表示の中断、明暗両テーマで文字を拡大してキーボードを表示したときの画面、既定のネットワークがない状態での日英翻訳も確認しています。端末の個別情報、スクリーンショット、生ログは掲載していません。

POCO X7 Proのロックを解除し、必要に応じて `ADB` を設定してください。複数の端末を接続している場合は `ANDROID_SERIAL` で対象を指定します。次のコマンドでデバッグ版とテスト用のAPKをインストールします。

```bash
bash scripts/install.sh --with-tests
```

アプリで指定のPLaMo GGUFを取り込んでからテストを1つずつ実行してください。`saf` は取り込む前でも実行できます。`ready` と `languages` はクリップボードの内容をテスト用の訳文に置き換えます。

```bash
mkdir -p .cache/smoke
bash scripts/smoke-device.sh ready .cache/smoke/ready.txt
bash scripts/smoke-device.sh languages .cache/smoke/languages.txt
bash scripts/smoke-device.sh all .cache/smoke/all.txt
bash scripts/smoke-device.sh share .cache/smoke/share.txt
bash scripts/smoke-device.sh settings .cache/smoke/settings.txt
bash scripts/smoke-device.sh long .cache/smoke/long.txt
bash scripts/smoke-device.sh resume .cache/smoke/resume.txt
bash scripts/smoke-device.sh stream .cache/smoke/stream.txt
bash scripts/smoke-device.sh layout .cache/smoke/light-ime.txt no
bash scripts/smoke-device.sh layout .cache/smoke/dark-ime.txt yes
```

- `ready` では日本語と英語を双方向に翻訳し、訳文をコピーしてUIDが異なるテストアプリに貼り付けます。
- `languages` では言語の検索と入れ替え、原文の自動判別、日韓の往復翻訳、簡体字中国語・繁体字中国語・アラビア語への翻訳を確認します。原文や言語を変えたときに前の訳文が消えることも確かめます。
- `all` では訳文の言語を順に切り替え、53言語それぞれで短いあいさつを翻訳します。訳文が空の場合や置換文字（U+FFFD）が含まれる場合は失敗です。訳の正確さや全言語の組み合わせは評価しません。
- `share` では共有されたテキストを翻訳し、共有ボタンを押すとAndroidの共有先選択画面が呼び出されることを確認します。訳文は外部に送信しません。「新しい翻訳」で入力に戻れることも確認します。
- `settings` では同じ英文を敬体と常体に訳し、文体を切り替えても原文や英語の訳文が残ることを確認します。
- `long` では長い英文を日本語に訳し、分割の進み具合と最初のトークンが出るまでの時間を確認します。訳文が512トークンを超え、原文の冒頭と末尾の部屋番号がどちらも訳文に残ることも確かめます。
- `resume` では翻訳中に画面を離れ、処理が終わるとネイティブセッションが解放されることを確認します。画面に戻ってもう一度翻訳できることも確かめます。
- `stream` では翻訳中に途中の訳文が表示され、「コピー」が表示されないことを確認します。中断すると途中の訳文が消え、再び翻訳できることも確かめます。途中の訳文を表示しない場合も計測できることと、中断したときの停止理由を確認します。
- `layout` ではテスト対象のActivityだけで明暗テーマを切り替え、文字を200%に拡大します。キーボードの上に原文欄と「翻訳する」が表示されることを確認し、実際に翻訳します。端末全体の設定は変えません。
- `saf` を実行する前に `Download/RodinMT/` に元のファイル名でGGUFを保存してください。標準のファイル選択画面でこのファイルを選び、取り込み後のSHA-256と翻訳結果を確認します。
- `invalid` では壊れたテスト用ファイルを選択結果として渡し、既存のモデルが変わらないことを確認します。
- `offline` はUSB接続時だけ実行してください。機内モードをオン、Wi-Fiをオフにして既定のネットワークがない状態で日英翻訳を確認し、終了時に設定を戻します。
- `review` では入力前、「貼り付け」を押している間、キーボードの表示中、翻訳後の画面をアプリのキャッシュに保存します。`missing` ではモデルを取り込む前の案内を確認します。

ログや画像はローカルに保存してください。コミットに含める必要はありません。

## 処理状況の読み方

設定で「翻訳の処理状況を表示」をオンにして翻訳を始め、画面下の「処理状況」を開きます。各値は翻訳を始めるたびにリセットされます。

| 項目 | 内容 |
|---|---|
| 翻訳区間 | 現在の区間と全区間の数です。出力が上限に達して原文を分け直すと、全区間の数が増えます。 |
| 入力トークン | モデルが処理した原文と言語指定などの合計です。 |
| プロンプト評価・プロンプト速度 | モデルが入力を処理した時間と、1秒あたりの入力トークン数です。 |
| 生成トークン・生成時間・生成速度 | 終了を示すトークンを除いた出力数、入力の処理後に訳文を生成した時間、1秒あたりの生成トークン数です。 |
| 最初のトークンまで | 「翻訳する」をタップしてから最初の出力トークンを受け取るまでの時間です。モデルを読み込んだ場合はその時間も含みます。 |
| キャッシュヒット | 区間ごとにKVキャッシュを消去するため、再利用したトークン数は0です。モデル自体はアプリが前面にある間は再利用します。 |
| 出力チャンク | 新しいトークンの生成をアプリに通知した回数です。複数のトークンをまとめて通知する場合があります。 |
| 合計時間 | モデルの準備や原文の分割を含め、翻訳を始めてからの経過時間です。 |
| 停止理由 | 翻訳中は現在の状態、終了後は最後の区間の終了理由や中断、エラーを表示します。 |

モデルは文章をトークンという単位に分けて処理します。アプリは原文を1区間あたり1,280トークン以内に分けます。1区間で使えるのは言語や文体の指定、原文、訳文を合わせて4,096トークンです。入力を処理した残りを訳文に使います。

出力が上限に達した場合は、その区間をさらに二つに分けて訳し直します。分け直すのは同じ箇所で2回までです。計測値にはやり直した処理も含みます。それでも収まらないときは途中までの訳文と上限の案内を表示し、以降の区間は翻訳しません。

## 言語コード、UTF-8、長文分割と計測のホストテスト

```bash
mkdir -p .cache/utf8
javac --release 11 -encoding UTF-8 -d .cache/utf8 \
  app/src/dev/rodin/mt/Language.java app/src/dev/rodin/mt/StreamingText.java \
  app/src/dev/rodin/mt/TextParts.java app/src/dev/rodin/mt/TranslationStats.java \
  tests/host/LanguageCheck.java tests/host/StreamingTextCheck.java tests/host/TextPartsCheck.java
java -cp .cache/utf8 dev.rodin.mt.LanguageCheck
java -cp .cache/utf8 dev.rodin.mt.StreamingTextCheck
java -cp .cache/utf8 dev.rodin.mt.TextPartsCheck
```
