# Traduzir o HXpad

[English](TRANSLATING.md) · **Português (Brasil)**

O HXpad é feito por músico para músico. Se você toca e fala outro idioma, a sua tradução põe o app no pedalboard de
mais gente. Quase tudo dispensa saber programar: é um arquivo de texto.

## Como fazer
1. Copie `app/src/main/res/values/strings.xml` (inglês, a base) para `app/src/main/res/values-<código>/strings.xml`.
   O código é o do idioma: `es` (espanhol), `fr` (francês), `de` (alemão). Para uma variante, `es-rMX`, `fr-rCA`.
2. Traduza só o texto entre as tags. Não mexa no `name="…"`, nos `%1$s` e `%1$d` (são o nome de um preset, um número…)
   nem no `\n` (quebra de linha), nem nas marcas que diagramam um aviso: `! ` e `✓ ` antes de um título, `• ` antes de um
   item, `→ ` antes do que fazer. O `app_name` pode ficar de fora: o nome do app é o mesmo em todo lugar.
3. Abra um pull request. O app Android segue o idioma do aparelho, então a tradução aparece assim que entra numa versão.

A versão de computador e a ponte hoje só têm inglês e português. Outro idioma nelas também pede código.

O arquivo precisa estar completo para entrar: o Check recusa uma tradução com um texto faltando, com um texto que a
base não tem ou com um `%1$s` perdido (o `python3 -I tools/translations_check.py` diz qual). Pela metade também vale:
abra o pull request como rascunho (draft) e outra pessoa pode continuar de onde você parou.

Sem GitHub? Abra uma issue com o arquivo anexado, a gente coloca no lugar.

## O que fica em inglês
- **Os nomes dos efeitos** (amps, pedais e cabs) e **os nomes dos knobs de cada efeito** (Drive, Mix, Threshold…) ficam
  em inglês em todos os idiomas, de propósito: é como a tela do aparelho, o HX Edit e todo manual e fórum os chamam.
  Eles vêm do aparelho e do `app/src/main/assets/catalog.json`, e não são traduzidos.
- **Nomes:** HXpad, HX Stomp, HX Edit, HXtra, TONE3000, NAM, Command Center.

## Os textos do próprio aparelho (`labels.json`)
Os nomes das categorias de efeito, das Configurações globais e das opções delas não estão no `strings.xml`. O aparelho
os escreve curtos e em inglês ("SnpshtUp", "Authentc"), e o `app/src/main/assets/labels.json` dá a cada um o texto
completo: a seção `"en"` em inglês e a seção `"pt"` em português do Brasil, cada uma no formato
`"o texto do aparelho": "o texto mostrado"`. Um texto sem entrada aparece como o aparelho o escreve.

Hoje o app só lê essas duas seções: `"pt"` quando o aparelho está em português, `"en"` em qualquer outro idioma. Então
um idioma novo fica com todo o `strings.xml` traduzido, e esses nomes continuam em inglês até o app aprender a ler uma
terceira seção. Isso pede uma mudança pequena em `shared/src/main/kotlin/br/app/hxpad/Labels.kt`, não só um arquivo. Se
você quer traduzi-los também, acrescente ao `labels.json` uma seção com o código do seu idioma (copie a `"pt"` e traduza
só o lado direito) e avise no pull request; se você programa, faça a mudança no `Labels.kt` no mesmo pull request.

## Como escrever
Pense em alguém da banda explicando no ensaio, não num manual.

- **Frase curta.** Uma ideia por frase. Ponto final no lugar de dois-pontos, travessão ou parênteses.
- **Palavra do dia a dia.** "Apagar", não "excluir permanentemente". Os termos que o músico já usa ficam: preset,
  snapshot, footswitch, bypass, IR, DSP.
- **Fale com a pessoa.** "Você", direto, sem "por favor" e sem "o usuário".
- **Botão começa com verbo** e tem de uma a três palavras: "Salvar", "Tentar de novo", "Procurar atualização".
- **Explicação em até duas frases.** Se precisa de mais, o texto está tentando fazer coisa demais.
- **Nada de tom de propaganda** ("incrível", "poderoso", "experiência").

## Português do Brasil
O app é em **pt-BR** (`values-pt-rBR`). Sem "ecrã", "telemóvel" ou "utilizador". Português de Portugal seria outra
tradução, em `values-pt-rPT`.
