# ビルドと実機確認

## ビルド入力

Windows Git Bashで `scripts/bootstrap.sh` を実行すると、Android API 36 / Build Tools 36・NDK r29・CMake 3.31.12・Ninja 1.13.2・llama.cpp b13171を固定したハッシュで取得します。llama.cppがArm KleidiAI v1.32.0を取得します。開発環境を再利用するときは `RODIN_CACHE_DIR` を設定できます。依存関係はGit管理に含めません。

デバッグ版は `bash scripts/build-apk.sh` でビルドします。配布用ビルドは `RELEASE=1`、`APK_KEYSTORE`、`APK_KEY_ALIAS`、`RODIN_APK_STORE_PASS` を安全に設定して同じスクリプトを実行します。値や鍵をリポジトリに追加しないでください。配布用ビルドに実機テストAPKは含まれません。

## Androidスモークテスト

v0.2.1の公開版はPOCO X7 Pro（Android 17）で、日英翻訳・コピーと他のアプリへの貼り付け、標準ピッカーからの実ファイル取り込み、異常ファイルの拒否、画面離脱・復帰、途中表示の中断、明暗の大文字＋IME、および既定のネットワークなしでの日英翻訳を確認済みです。端末の個別情報、スクリーンショット、生ログは掲載していません。

対象はロック解除したPOCO X7 Pro。`ADB` は必要に応じて指定。デバッグAPKとテストAPKを導入し、アプリで指定のPLaMo GGUFを取り込んでから実行してください（`saf`は未導入の試験にも対応）。テストは別アプリへの貼り付けを含むため、`ready` はクリップボードをテスト訳文に置き換えます。

```bash
bash scripts/install.sh --with-tests
mkdir -p .cache/smoke
bash scripts/smoke-device.sh ready .cache/smoke/ready.txt
bash scripts/smoke-device.sh resume .cache/smoke/resume.txt
bash scripts/smoke-device.sh stream .cache/smoke/stream.txt
bash scripts/smoke-device.sh layout .cache/smoke/light-ime.txt no
bash scripts/smoke-device.sh layout .cache/smoke/dark-ime.txt yes
```

- `ready`: 日英の変換と、完成訳を異なるUIDのテストアプリへ貼り付ける操作。
- `resume`: 翻訳中に画面を離れると、実行終了後にネイティブセッションを解放すること。画面復帰後に再翻訳できること。
- `stream`: 途中表示、コピーの非表示、中断で途中訳が消えること、再翻訳。
- `layout`: Activityのみの明暗・文字倍率200%指定で、IME表示中の原文欄と翻訳ボタンを確認し実際に翻訳。端末全体の設定は変えません。
- `saf`: `Download/RodinMT/` に正規名のGGUFを置きます。標準ファイルピッカーで実ファイルを選び、保存後のSHA-256と翻訳を確認します。
- `invalid`: 壊れたローカル試験ファイルをピッカー結果として渡し、既存モデルが変わらないことを確認します。
- `offline`: USB接続でのみ実行してください。機内モードON・Wi-Fi OFF・既定ネットワークなしで日英を確認し、終了時に設定を戻します。
- `review`: 空画面・IME・翻訳済みの実機キャプチャをテスト対象のキャッシュに保存します。`missing` は未導入時の案内を確認します。

テストは直列に実行してください。ログや画像はローカルに置き、コミットに含める必要はありません。

## UTF-8ホストテスト

```bash
mkdir -p .cache/utf8
javac --release 11 -encoding UTF-8 -d .cache/utf8 \
  app/src/dev/rodin/mt/StreamingText.java tests/host/StreamingTextCheck.java
java -cp .cache/utf8 dev.rodin.mt.StreamingTextCheck
```
