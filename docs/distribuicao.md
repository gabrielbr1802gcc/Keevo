# Distribuição e assinatura

O identificador Android é `app.keevo`. Atualizações precisam do mesmo identificador, chave de assinatura e versionCode crescente. Não desinstalar para atualizar: a desinstalação remove os dados locais.

## Assinatura local

A distribuição original possui chave própria em `private/keevo-release.jks`, com configurações em `private/signing.properties`, ambos fora do Git. Manter cópia privada desse diretório e de sua senha. Não publicar chave nem senha em releases, issues ou workflows.

Contribuidores podem compilar debug sem essa configuração. Para criar uma distribuição independente, gerar uma chave própria com keytool e colocar em `private/signing.properties`:

```properties
storeFile=../private/keevo-release.jks
storePassword=SUA_SENHA_PRIVADA
keyAlias=keevo
keyPassword=SUA_SENHA_PRIVADA
```

O caminho é relativo a `android/`. Não usar os valores literais de exemplo como senha. O diretório private/ é ignorado pelo Git.

```sh
cd android
./gradlew :app:assembleRelease
```

Com assinatura configurada, o artefato fica em `android/app/build/outputs/apk/release/app-release.apk`. Sem ela, o Gradle gera release não assinado, que não é instalável diretamente. Não distribuir esse arquivo como se estivesse pronto.

Verificar assinatura com apksigner, manifesto/permissões com aapt e hash SHA-256 antes de publicar. Publicar somente APK assinado, checksum e código-fonte correspondente com a licença GPL-3.0. Nunca incluir private/, local.properties, bancos pessoais ou backups.

A restauração JSON mantém uma única cópia de recuperação dentro do armazenamento privado do app. Exportar manualmente antes de desinstalar; essa cópia também é removida na desinstalação.
