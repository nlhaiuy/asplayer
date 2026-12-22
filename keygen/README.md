# 密钥生成器（keygen）

本机生成 asplayer 新签名密钥的极简 Android 应用，独立子项目，不并入主工程构建。

- 包名 `com.nlhaiuy.keygen`，应用名「密钥生成器」，无网络权限（CI 构建时校验 APK 权限表）。
- EC P-384（secp384r1）自签名证书，证书签名 SHA384withECDSA，有效期 10000 天，PKCS12 密钥库（`.p12`，Gradle 可直接用；
  Android 无 JKS）。别名默认 `asplayer`，密钥与密钥库同一密码（至少 8 位）。
- 生成后保存到「下载/release.p12」，显示证书 SHA-256 指纹，
  可复制整文件单行 base64 与指纹。base64 与密码只填 GitHub Secrets，不要发给任何人。
- 运行时零第三方依赖：证书用 JCA + 手写 DER 编码组装（不用 BouncyCastle，
  Android 框架裁剪版 BC 在 boot classpath 会遮蔽应用内同名类）；
  生成逻辑由 CI 单元测试验证（回读 PKCS12、校验别名/私钥/证书签名/有效期）。
- 生成器本身用 CI debug 签名，只在本机生成密钥，不参与 asplayer 签名链；
  每次 CI 构建 debug 签名可能不同，更新安装可能需先卸载旧版（不影响已生成密钥文件）。

构建：推 `keygen/**` 分支触发 `.github/workflows/keygen.yml`，
发布 pre-release `keygen-<run_number>`，只含 `asplayer-keygen.apk`。
本地等价命令：`./gradlew -p keygen testDebugUnitTest assembleRelease`
