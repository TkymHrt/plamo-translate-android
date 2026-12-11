# PLaMo Translate Android（端末翻訳）

POCO X7 Pro向けの日英・英日オフライン翻訳アプリ。端末に取り込んだ **PLaMo 3 Translate 0.8B Q4_K_M** だけを使用します。モデルは同梱せず、アプリに `INTERNET` 権限はありません。Preferred Networksの公式アプリではありません。

Offline Japanese–English translation for Android using a locally imported PLaMo GGUF. Built and tested for POCO X7 Pro.

## 使う

1. APKをインストールし、「端末翻訳」を開きます。
2. 初回は [公式の `plamo-3-translate-0.8b-Q4_K_M.gguf`](https://huggingface.co/pfnet/plamo-3-translate-0.8b-GGUF/blob/437115d67f543bcf630eac1cdc0735f8cdee4b2e/plamo-3-translate-0.8b-Q4_K_M.gguf)（573,126,848バイト）を端末に保存し、「GGUFファイルを選ぶ」から取り込みます。端末内でSHA-256を検証します。
3. 方向を選んで原文を入力し、「翻訳」。処理中は「中断」、完成後は「コピー」できます。「設定」で訳文の途中表示を有効にできます（初期値OFF）。

長文が上限に達した場合は分割してください（入力2,500 UTF-16コード単位・テンプレート込み896トークン、出力512トークン）。

同じ署名での上書きインストールでは取り込み済みのモデルを引き継ぎます。別署名では上書きできません。アンインストールや「データを消去」をすると取り込み済みモデルも消えるため、更新のためにアンインストールしないでください。

## ビルド（Windows Git Bash）

JDK 17以上、`curl`、`unzip`、`tar`、端末に導入する場合は `adb` が必要です。初回はSDK・NDK等を約1 GB取得します。機種のARM命令セットに合わせたビルドで、他機種の互換性は未確認です。

```bash
bash scripts/bootstrap.sh
bash scripts/build-native.sh
bash scripts/build-apk.sh
bash scripts/install.sh
```

アプリは `build/apk/rodin-mt.apk`。`adb` がPATHにない場合は `ADB` に `adb.exe` のパスを指定してください。開発署名鍵は `.cache/debug.keystore` に生成され、Gitに含まれません。既存のデバッグ版を更新する場合は `APK_KEYSTORE` で元の署名鍵を指定します。配布用の署名は [ビルドとテスト](docs/testing.md) を参照してください。

## 実装と検証

- `app/` — Android UI、標準ピッカーでの取り込み、日英切替、中断、コピー、任意の途中表示。システムの明暗テーマとIMEインセットに対応。
- `native/` — llama.cpp JNI。CPU 4スレッド・コア自動配置。モデルと生成用ワーカーは前景で再利用し、画面を離れたら処理を止めて解放。常駐サービスなし。
- `tests/` — 現行アプリだけの実機スモークテストとUTF-8テスト。[再現手順](docs/testing.md)

## ライセンス

アプリコードはソース公開のみで、アプリコード独自の配布ライセンスは未指定です。モデル・依存関係にはそれぞれのライセンスが適用されます。モデルの利用条件は [公式モデルカードの License 欄](https://huggingface.co/pfnet/plamo-3-translate-0.8b-GGUF#license) を参照してください。[第三者ライセンス情報](THIRD_PARTY_NOTICES.md)
