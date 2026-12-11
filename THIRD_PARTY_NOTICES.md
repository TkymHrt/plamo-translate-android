# 第三者ライセンス情報

この文書は、本リポジトリ独自のアプリコードにライセンスを付与するものではありません。

| 対象 | ライセンス情報 | 取り扱い |
|---|---|---|
| llama.cpp b13171 | [MIT LICENSE](https://github.com/ggml-org/llama.cpp/blob/b13171/LICENSE) | `scripts/bootstrap.sh` が固定したソースを取得。APKにライセンス文書を含めます。 |
| Arm KleidiAI v1.32.0 | [上流のライセンス文書](https://github.com/ARM-software/kleidiai/tree/v1.32.0/LICENSES) | llama.cppの依存関係。ビルドしたAPKに上流のライセンス文書を含めます。 |
| PLaMo 3 Translate 0.8B Q4_K_M（Preferred Networks） | [PLaMo Community License](https://plamo.preferredai.jp/info/plamo-community-license-ja) ・ [公式モデルカードの License 欄](https://huggingface.co/pfnet/plamo-3-translate-0.8b-GGUF#license) | 重みはリポジトリやAPKに含めません。利用者が公式配布元から取得します。 |

SDK、NDK、ビルドツールはリポジトリに含めず、それぞれの配布元から取得します。APKまたはモデルを第三者に配布する前に、適用条件を確認してください。
