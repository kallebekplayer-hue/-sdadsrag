# CorteLab — ragdoll e cortes (Forge 52 / Minecraft 1.21.1)

## Compilar (JDK 21 e internet)
    ./gradlew physicsTest   # testes do motor
    ./gradlew build         # jar em build/libs
    ./gradlew runClient     # abre o jogo
No Windows use `gradlew.bat`. O workflow em `.github/workflows` compila no GitHub.

**Estado:** o pacote `physics` foi compilado e testado. A camada Forge foi escrita
conferindo parte das assinaturas nos fontes do Forge 1.21.1, mas esta versão NÃO foi compilada nem jogada.

## Controles
- **Morte** de qualquer mob vira ragdoll; **queda** maior que ~4 blocos também (ele levanta se sobreviver).
- **Atacar um corpo:** mão empurra, espada corta (agachado = corte vertical), machado arranca a junta.
- **G (segurar):** agarra e arrasta; solte em movimento para arremessar. **R:** arranca o membro agarrado.

## Comandos (permissão 2)
| Comando | Efeito |
|---|---|
| `/cortelab ragdoll @e[type=cow,distance=..10]` | converte entidades vivas |
| `/cortelab poder fenda` | lâmina rápida que atravessa vários alvos |
| `/cortelab poder retalhar [1-8]` | cortes múltiplos no alvo mirado |
| `/cortelab poder horizonte [graus]` | corte enorme que também divide blocos |
| `/cortelab dominio 12` / `dominio off` | domínio com cortes automáticos (30 s) |
| `/cortelab explode 12`, `clear`, `debug`, `gore` | testes |
| `/cortelab quality 8`, `gravity 18` | ajuste da física |

## Como funciona
O modelo de cada mob é desenhado num buffer que grava os vértices; cada 24 vértices
formam um cubo. Cubos principais viram corpos ligados por juntas; camadas e detalhes
acompanham o corpo vizinho. O corte divide o poliedro por um plano e fecha as duas
metades com carne e osso. A simulação é local em cada cliente; o servidor cuida do dano.

## Limitações
- Modelos que não usam cubos (alguns mods) continuam com a morte normal; o Ender Dragon não é ocultado.
- Sombra, fogo e nome do mob podem continuar visíveis enquanto o modelo está oculto.
- Cortes e golpes em corpos são vistos só por quem os fez (poderes são vistos por todos).
- Fragmentos de bloco usam uma única textura em todas as faces.
- A distorção espacial é só um traço luminoso (sem shader); não há sombra projetada.
- Custo da física no teste: cerca de 24 ms por tick com 16 corpos, na thread do cliente.
