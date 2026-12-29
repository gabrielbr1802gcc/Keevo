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

Verificar assinatura com apksigner, manifesto/permissões com aapt e hash SHA-256 antes de publicar. A pré-release RC.5 inclui o APK oficial assinado e a distribuição ZIP do backend, cada um acompanhado de seu arquivo SHA-256. O código-fonte da tag mantém a licença GPL-3.0-only. O APK Dev permanece local. Nunca incluir private/, local.properties, bancos pessoais ou backups.

A restauração JSON mantém uma única cópia de recuperação dentro do armazenamento privado do app. Exportar manualmente antes de desinstalar; essa cópia também é removida na desinstalação.

## Instalação da RC.5

Na pasta dos arquivos baixados, verifique os dois artefatos antes de usá-los.

```sh
sha256sum -c Keevo-0.4.0-rc.5.apk.sha256
sha256sum -c keevo-server-0.4.0-rc.5.zip.sha256
```

Instale o APK oficial sobre a RC.4. O pacote continua `app.keevo` e o
versionCode passa de 10 para 11. Não é necessário desvincular o aparelho.
A atualização preserva Room 7 e não exige migração do servidor SQLite 3.

O ZIP do servidor contém a distribuição Gradle e a CLI. Não é o backup
financeiro. A API do servidor `63a1201` continua compatível. O novo comando
administrativo requer a CLI desta distribuição. Consulte o [guia do operador](../server/README.md)
antes de trocar qualquer ferramenta ou executar o procedimento de substituição.
