# Fazenda VS Curral

App Android para o curral: conecta no bastão leitor de chip por Bluetooth,
monta o lote (chip + peso de cada animal) e envia para o sistema Fazenda VS.

## Como funciona (versão 1)
1. Parear o bastão no Bluetooth do celular (uma vez).
2. Abrir o app → **Conectar bastão** → escolher o bastão.
3. Passar o bastão em cada animal: o chip entra na lista com um bip.
4. Digitar o peso de cada animal (por enquanto manual; a balança automática
   entra quando tivermos o protocolo dela).
5. **Fechar lote e enviar** → manda tudo pro sistema Fazenda VS.
6. Engrenagem (⚙) = configurar o endereço do sistema e a fazenda.

## Montar o APK
O APK é montado automaticamente pelo GitHub Actions (ver `.github/workflows/build.yml`).
O arquivo `app-debug.apk` fica disponível na aba **Actions** (artefato) e também
numa **Release** chamada `apk-latest`.

## Próximo
- Integração automática da balança (pendente do protocolo Bluetooth do fabricante).
- Lado do servidor no Fazenda VS Gado para receber e mostrar o lote.
