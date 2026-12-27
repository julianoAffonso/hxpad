# Roteiro no aparelho: o que só uma pessoa confere

[English](DEVICE-CHECKLIST.md) · **Português (Brasil)**

Os testes do repositório rodam sem aparelho, e o `tools/unit-check.sh` confere o protocolo num HX Stomp de verdade pelo
computador. Sobra o que só se vê com o tablet (ou o celular) na mão e o aparelho ligado num amplificador: o toque, a tela,
o som, o LED, o pedal. Este roteiro é essa sobra, na ordem que gasta menos tempo e com o mais arriscado primeiro. Cada item
é uma linha: o que fazer → o que tem de aparecer. O que cada item cobre na matriz está em [COVERAGE.md](COVERAGE.md).

Marcas: **[GRAVA]** escreve na memória do aparelho (presets, IRs ou Configurações globais); os outros mexem só no preset
em edição e são descartados. **[1ª vez]** nunca rodou num aparelho.

## Antes de começar (5 min)

- Um backup feito agora pelo próprio app (lista de presets → ⋮ → Backup), guardado **fora** do tablet, e um segundo, de
  outro dia, guardado em outro lugar. Todo item [GRAVA] conta com eles.
- Um preset **vazio** para os testes (aqui chamado de V) e um segundo vazio (W) para os itens que salvam. Não
  use uma posição que o `desk audit` lista com "no document on the unit": o backup não tem nada dela, e o Restaurar tudo a
  deixa como está.
- Anotar: o firmware do aparelho (Sobre), o preset em que ele estava, o BPM (Configurações → MIDI/Tempo), o nível do VOLUME.
- Violão ou guitarra ligado, som saindo. Um pedal de expressão em EXP 1, se houver.

## 1. O que grava a memória (25 min)

Fazer primeiro, com a cabeça fresca. Depois de cada item, conferir no visor do próprio aparelho.

1. **[GRAVA]** Em V: adicionar um bloco, tocar no ícone Salvar → o ícone apaga; ir a outro preset e voltar → o bloco está lá.
2. **[GRAVA]** Em V: ⋮ → Salvar como…, posição W, outro nome → aviso de que W será substituído; depois W tem o bloco e o nome, V continua igual.
3. **[GRAVA]** Em V com uma alteração: seta › → pergunta Salvar / Descartar / Cancelar; conferir os três (Cancelar fica; Descartar perde; Salvar guarda).
4. **[GRAVA]** Lista: segurar um preset seu com tempo próprio → Copiar; segurar W → Colar → W igual ao original, **inclusive o BPM** (comparar no visor).
5. **[GRAVA]** Lista: segurar W → Renomear → nome novo na lista e no visor, sem carregar W.
6. **[GRAVA]** **[1ª vez]** Restaurar tudo: abrir o backup feito agora (Abrir arquivo… → o zip) → Restaurar tudo… → confirmar → mensagem com W e V "gravados" e o resto "já iguais"; V e W vazios de novo; seu preset principal igual; BPM e VOLUME como anotados.
7. **[GRAVA]** **[1ª vez]** Restaurar tudo de novo, sem mudar nada → "0 gravados", e nada pisca no aparelho.
8. **[GRAVA]** **[1ª vez]** Restaurar tudo a partir do `.hxb` do próprio HX Edit, feito deste aparelho: antes, mude um botão de um preset que está no backup e salve; depois abra o `.hxb` → Restaurar tudo… → esse (e o que mais diferir) é gravado, o resto fica "já igual", uma posição vazia no backup fica como está, e o aparelho volta ao preset em que estava. Se parar, anote a posição e o motivo.
9. **[GRAVA]** Configurações → Preferências: trocar uma opção e destrocar → o visor do aparelho acompanha as duas vezes.
10. **[GRAVA]** Configurações → Global EQ: ligar com um corte forte de agudos → o som muda; desligar → volta. ("Ligado" tem de ser EQ atuando.)
11. **[GRAVA]** Footswitch → Ao segurar (FS2): escolher "função do aparelho: Afinador" → o app avisa que vale para todos os presets e pede confirmação; segurar FS2 → afinador. Voltar ao que era.
12. **[GRAVA]** **[1ª vez]** Footswitch → Ao segurar (FS2): "ligar e desligar este bloco" → o app escolhe um footswitch escondido sozinho; segurar FS2 → o bloco liga e desliga. Desfazer; conferir que Configurações → Footswitches voltou ao anotado.
13. **[GRAVA]** Bloco de IR em V: lista de IRs → importar um `.wav` do tablet → aparece no primeiro slot livre e o bloco aponta para ele; segurar → renomear; segurar → remover.
14. **[GRAVA]** Bloco NAM em V: importar um `.nam` do tablet → idem; a carga medida sobe; remover.
15. **[GRAVA]** Configurações → More Blocks: ligar → num preset de 8 blocos aparece "+"; adicionar o nono → aceito, DSP sobe. Desligar de novo se era o estado anotado.

Ao fim: `tools/unit-check.sh` do computador (ou a comparação com o backup) confirma que nada além de V e W mudou.

## 2. Preset em edição: blocos e botões (20 min)

Tudo em V, sem salvar. No fim, Menu → Descartar alterações….

16. Adicionar bloco (Distorção), trocar o modelo, arrastar para outra posição e para a fileira de baixo, remover → a cadeia do app e o visor do aparelho iguais a cada passo.
17. **[1ª vez]** Botão giratório: arrastar para cima e para baixo (faixa inteira em uns 200 dp), devagar (ajuste fino), começando de lado (segue o arco) → o som acompanha sem atraso; um toque só não muda nada.
18. **[1ª vez]** Dois toques (ou segurar) num botão → janela do valor digitado com "Padrão: x"; digitar → o valor exato no visor.
19. **[1ª vez]** Um botão que é uma escolha (o Mic de um cab, a divisão de nota de um delay) → os valores pelo nome, e o visor do aparelho mostra o mesmo nome para cada um escolhido.
20. Cadeado fechado → arrastar não muda valor; rolar um modelo de muitos botões sem girar nenhum.
21. **[1ª vez]** Bloco ⋯ → Copiar; segurar uma posição livre → Colar → modelo, valores e ligado/desligado iguais.
22. **[1ª vez]** Colar por cima de um bloco de outro modelo → confirmação; depois o bloco novo, sem as atribuições do antigo.
23. **[1ª vez]** Copiar um bloco que tem footswitch e um botão no pedal, de um preset seu; colar em V → vêm o FS, a cor, o nome, o controlador com mínimo e máximo; pisar e mexer no pedal confirma.
24. **[1ª vez]** Colar o mesmo bloco onde o FS já está em uso → o bloco entra e um aviso diz o que não veio e por quê.
25. **[1ª vez]** Estrela num modelo da lista → prateleira "★ Favoritos" no topo; fechar e abrir o app → continua lá.
26. **[1ª vez]** ⋯ → "Salvar como meu padrão" num modelo; adicionar o mesmo modelo em outra posição → nasce com esses valores; ⋯ → limpar → nasce de fábrica.
27. Amp: "+ Cab" → par montado; alternar as metades; mexer no cab; "Cab…" → tirar.
28. **[1ª vez]** Duas fileiras: S abre o split, trocar para Crossover e A/B; setas mudam a posição do split e do mix → o visor mostra o mesmo desenho; o som de cada lado confere. Depois, com cabos: IN → Roteamento → Duas, "Um em cada linha", um instrumento em Input L e outro em R, "A no L, B no R", um cabo em cada saída Main → cada saída traz só o seu instrumento.
29. Painel IN: "De:" Return L/R e USB 5/6 → o som some/entra conforme a origem; gate, threshold e decay mudam o som. Painel OUT: level e pan.
30. Topo: arrastar o VOLUME → o nível muda; segurar → o que o botão físico controla, inclusive "Nada".
31. Tocando: as barras de IN e OUT se mexem; "medido" ao lado do DSP muda ao ligar um bloco pesado.
32. **[1ª vez]** Abrir de arquivo um preset que tenha delay ou modulação com sincronia de tempo (o tipo que o firmware v4 descarta) → ou carrega inteiro, ou aparece a mensagem "O aparelho não guardou o preset…"; nunca um preset vazio em silêncio.

## 3. Footswitches, controladores, snapshots (15 min)

33. Bloco → FS1 → o LED do FS1 acende na cor da categoria; pisar liga e desliga o bloco. Momentâneo → só enquanto pisado.
34. Nome e cor do LED do FS, na mesma janela → o visor e o LED mostram.
35. Botão → "O que controla" → EXP 1 com mínimo e máximo → o pedal varre só essa faixa.
36. Botão → FS2 → pisar alterna entre as duas pontas. Botão → Snapshots → cada snapshot guarda o seu valor.
37. Botão → MIDI CC (se houver de onde mandar CC) → o valor obedece ao CC.
38. Snapshot 2 → renomear, cor → visor e LED; Copiar no 1, Colar no 3 → igual ao 1.
39. **[1ª vez]** Num snapshot, desligar um bloco; trocar de snapshot e voltar → o bloco volta desligado só naquele.

## 4. Command Center (10 min)

40. **[1ª vez]** A tela nova: o desenho do aparelho, cada origem tocável, com a linha e o conector dela acendendo sob o dedo; no celular, a lista. Os valores de um comando pelo nome (Tocar, Parar, uma tecla) → a página Command Center do aparelho diz o mesmo.
41. Ao carregar o preset → MIDI CC (Instant 1) → fica aceso no desenho; sai pelo MIDI OUT ao recarregar o preset (se houver onde ver).
42. FS3 → Snapshot → pisar FS3 troca de snapshot (o aparelho cria o nó do footswitch sozinho).
43. **[1ª vez]** FS3 → Ao segurar → "enviar um comando" → segurar dispara; tirar → não dispara mais.
44. **[1ª vez]** Depois de mexer só num comando, o ícone Salvar está aceso.

## 5. Arquivos e backup (15 min)

45. Lista → Exportar `.hxp` de um preset seu; em V, Abrir arquivo → a cadeia inteira; nada salvo.
46. **[1ª vez]** Abrir em V um `.hlx` exportado pelo HX Edit de verdade → cadeia, valores, footswitches, snapshots; o aviso lista o que não veio; **ouvir** e conferir o BPM.
47. **[1ª vez]** Abrir o backup `.hxb` do HX Edit → lista dos presets → um deles entra em V.
48. **[1ª vez]** Exportar `.hlx` daqui e abrir **no HX Edit** → abre sem erro e soa igual. (A última vez que o HX Edit é preciso.)
49. Backup → escolher o Google Drive → progresso até o fim, "ok"; o zip abre de volta e lista os presets pelo nome.
50. Do backup aberto, tocar num preset → entra em V, não salvo.

## 6. Pela rede (15 min, precisa do computador)

51. **[1ª vez]** No computador com o aparelho no USB: `desk bridge`. No tablet, sem cabo: Conectar pela rede → a ponte aparece sozinha → digitar o código → conecta.
52. **[1ª vez]** Girar um botão e trocar de preset → parece ao vivo, como no cabo.
53. **[1ª vez]** Deixar parado 5 minutos → continua conectado.
54. **[1ª vez]** Desligar o Wi-Fi do tablet 10 s e religar → mensagem clara; "Tentar de novo" reconecta.
55. **[1ª vez]** Sobre → Desconectar → a ponte mostra a saída; um segundo aparelho Android consegue entrar. QR code pela câmera → o app pergunta antes de parear.

## 7. Telas e tamanhos (15 min)

56. **[1ª vez]** Celular de verdade em pé: topo em duas linhas, cadeia de quatro por linha com a linha do sinal contínua, "+ Caminho B", ações que cabem e "⋯".
57. **[1ª vez]** Celular deitado: voltar visível, oito por linha; um diálogo de texto com o teclado aberto ainda mostra o campo e o OK.
58. **[1ª vez]** Celular: abrir um comando do Command Center → a janela para quieta (não fica redesenhando) e os campos têm largura fixa.
59. **[1ª vez]** Tablet em pé: a cadeia cabe em uma linha de oito; girar o tablet no meio de uma edição não perde nada.
60. **[1ª vez]** Arrastar um bloco segurando até o caminho B recolhido no celular → hoje não abre: confirmar que "Mover" resolve.
61. **[1ª vez]** Configurações redesenhadas: as nove páginas abrem; busca; com o tablet em português, tudo em português (trocar o idioma do Android com o app aberto: os nomes das configurações acompanham); ler as linhas de ajuda e marcar as erradas.
62. Ícone na tela inicial do tablet.

## 8. Sobre, atualização, firmware (10 min; os dois últimos em sessão própria)

63. **[1ª vez]** Sobre → Procurar atualização → "em dia" ou a oferta com as novidades; "Agora não" some até amanhã. (Precisa de uma versão publicada.)
64. **[1ª vez]** Com um firmware que responde ao comando de recursos (v5): Sobre mostra a lista de recursos e os slots NAM. Com a v4: nada aparece e o app funciona igual.
65. **[1ª vez]** Sobre → Experimentar um firmware pela RAM: os cinco arquivos, o plano, a execução; religar pela tomada desfaz. Sessão própria, depois de rodar pelo computador (`desk ramrun`).
66. **[1ª vez]** O firmware original 3.80 pela RAM e uma volta pelas telas: nada do HXtra aparece (nem More Blocks, nem NAM, nem "Nada" no VOLUME, nem segurar), e nada do que aparece é recusado.

## Conta

66 itens; 15 gravam a memória; 37 nunca rodaram num aparelho. Sem os dois últimos: cerca de 2 h 20 min.
