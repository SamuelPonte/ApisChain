# ApisChain · contexto do projeto (Fase 3, a partir da versão simples)

Trabalho prático de Computação Distribuída (3.º ano, Eng. Informática, IPT, 2026/2027, Prof. António Manso).
Grupo: Samuel Ponte (27227) e André Vassalo (27454).
Ideia: Blockchain ID para certificar a origem do mel. Apicultores, apiários e lotes têm identificadores; DGAV, Laboratório e Certificador DOP emitem credenciais assinadas; o consumidor verifica o lote (o código que está no QR do frasco).

## Porque há uma versão simples
A 26 nov o professor disse que a árvore de Merkle não é precisa nesta fase (vai dar a matéria mais à frente). A Fase 2 passou a ser só o que foi pedido, com uma complexidade parecida à do Templar2026_DigitalID das aulas:
1. uma blockchain;
2. um protocolo de consenso;
3. um serviço de identidade digital (Blockchain ID);
4. uma aplicação no NetBeans que o mostre a funcionar.

A versão completa (árvore de Merkle, 4 nós simulados, regras de negócio, frascos, lojas e fraudes, interface com vários painéis) está na branch `versao-completa` e o seu contexto em `docs/CONTEXTO_versao_completa.md`. Pode servir de referência na Fase 3, mas a Fase 3 parte da versão simples e mantém o seu nível de complexidade.

## Fases e prazos
- Fase 1 (outubro): relatório inicial de 1 página. Entregue.
- Fase 2: relatório entregue a 1 dez 2026 (PDF assinado pelos dois); pitch com demonstração feito a 2 dez. PoC num só computador, com a versão simples.
- **Fase 3: relatório final e defesa a 11 jan 2027 (no mesmo dia).** Sistema completo numa rede P2P (Java RMI, como nas aulas), defesa individual com desafio de código SEM IA. Parte da versão simples, que está no `main`.
- O trabalho conta também para as microcredenciações "Fundamentos de Blockchain" e "Algoritmos de Consenso" (relatório em PDF assinado digitalmente pelos dois).

## Decisões em vigor
- Java, projeto NetBeans (Ant), compilado para Java 17. Interface Swing com `.form` do NetBeans, como nas aulas.
- Hash SHA3-256 em Base64; assinaturas SHA3-256withRSA.
- Um bloco guarda várias transações em Base64 e a raiz da árvore de Merkle delas; o hash do bloco usa a raiz (#33) e o número de transações, para apanhar a última repetida (#37). A `MerkleTree` vem do `Distributed_2025` do professor, com SHA3-256 e duas correções (último elemento de um nível ímpar e `isValid`). O consenso verifica cada transação contra a cadeia mais as já aceites para o bloco; as recusadas ficam de fora. Sem nonce nem dificuldade (não há mineração).
- Consenso Proof of Authority com votação. As autoridades (DGAV, Laboratório e DOP) estão declaradas no bloco de génese. O proponente roda (o bloco n é proposto pela autoridade n módulo 3), verifica as regras, cria o bloco e assina o hash; as outras confirmam que o bloco está íntegro e assinado pelo proponente e votam (assinam o hash). O bloco entra com 2 assinaturas em 3; a do proponente conta como uma.
- Proponente desligado (#11): a tentativa k do bloco n é da autoridade (n + k) módulo 3. Passa a vez ao fim de 5 segundos e a tentativa 2 espera o dobro. Cada autoridade só assina um bloco por índice (guardado no disco), por isso nunca entram dois blocos com o mesmo índice. Quem vota guarda o bloco e, se o proponente cair, acaba-o. Ao verificar, aceita-se qualquer autoridade da génese como proponente, porque quem recebe não sabe se houve tempo limite.
- Limitação conhecida: se uma autoridade estiver desligada e as outras duas assinarem cada uma o seu bloco no mesmo índice, não entra nenhum enquanto ela não voltar. Para ser raro, as tentativas estão afastadas no tempo e as ligações RMI desistem ao fim de 2 segundos (por omissão esperaram 21).
- Pressuposto: as autoridades não mentem de propósito (sem nós bizantinos). PBFT fica como evolução e exige pelo menos 4 validadores (3f + 1).
- Dois modos: local (só nos testes, com as chaves das três autoridades no mesmo programa) e em rede (#11 e #12: a aplicação corre um nó por interveniente, cada autoridade só com a sua chave e cada nó com a sua cópia da cadeia).
- Rede P2P (Fase 3) com Java RMI, como no `Distributed_2025` do professor: cada nó é um objeto remoto (`UnicastRemoteObject`) com uma interface remota; liga-se a outro pelo endereço `//host:porta/nome`; propaga transações e blocos chamando o mesmo método em todos os nós que conhece (se já tem o dado, não faz nada); um nó que dá `RemoteException` sai da lista. Tudo o que chega da rede é verificado (assinaturas e regras).
- Regras dos validadores (só de segurança): a assinatura verifica com a chave do autor que está na cadeia; cada tipo de credencial só é emitido pelo papel certo; o id da credencial é único; o DID do apicultor tem de ser o derivado da sua chave pública e só se regista uma vez; só a DGAV revoga, uma vez e só credenciais que existem.
- 5 tipos de credencial: `REGISTO_APICULTOR` e `REGISTO_APIARIO` (DGAV), `LOTE` (apicultor), `ANALISE_LOTE` (Laboratório), `CERTIFICADO_ORIGEM` (DOP).
- RGPD: na cadeia só ficam DIDs, chaves públicas, ids, tipos e o HASH de cada credencial, e as revogações. A credencial completa (nomes, moradas, resultados) fica fora da cadeia, no `OffChainStore`.
- Identidade: o DID é derivado da chave pública; a chave privada fica em ficheiro cifrada com palavra-passe (AES-GCM e PBKDF2, do Templar ver2); ecrã de entrada baseado no TemplarLogin.
- Verificar um lote: a cadeia tem de estar íntegra e cada credencial do lote não pode estar revogada, tem de ser igual à ancorada (mesmo hash) e assinada pelo emissor. Resultado AUTÊNTICO ou NÃO CONFIAR.
- Tudo simulado: entidades e dados fictícios.

## Organização do trabalho
- Repositório GitHub público; cada tarefa é uma issue com dono (ver `CONTRIBUTING.md`). Merge com merge commit, para as branches ficarem visíveis.
- A versão simples foi feita pelo Samuel a 26 nov (branch `versao-simples`). Os dois têm de conhecer todas as classes: a defesa é individual.
- Material do professor (fora do repositório, na pasta partilhada `computacao_distribuida`): `Templar2026_DigitalID.zip`, `Templar2026_ver2.zip`, `BlockChainGUI.zip`; para a Fase 3, `Distributed_2025.zip` (rede P2P com RMI, transações, mineração distribuída e `utils/MerkleTree`), `java_RMI_2026.zip` e `FichaSD_RMI.pdf`.

## Regras de estilo (obrigatórias)
- Código simples e parecido com o do professor (Templar2026, Templar2026_DigitalID): a defesa é sem IA e os alunos têm de dominar cada linha.
- Nomes de classes e métodos em inglês, como nas aulas; comentários em português europeu, passo a passo.
- Campos privados alterados só por métodos `set`/`add` próprios.
- Português europeu em tudo; NUNCA usar travessões ("—") em código, comentários, documentos ou respostas.
- Quando se adapta código das aulas, indicar a origem no cabeçalho da classe e descrever as alterações.

## Estado (9 dez 2026)
A versão simples está no `main` desde o PR #32 (cerca de 3 400 linhas); compila e os dois testes passam (`TesteApisChain` com 23 verificações e `TesteIdentidade` com 26). A branch `versao-simples` fica como a versão entregue na Fase 2.
- `apischain.utils`: `SecurityUtils` (hash, RSA, chaves em ficheiro com AES-GCM e PBKDF2), `Conversion`.
- `apischain.core`: `Block` (índice, data, hash anterior, transações, raiz de Merkle, proponente, assinatura e votos), `MerkleTree` (raiz, prova e verificação; desde a #33), `Vote`, `BlockChain` (`add` com 3 verificações, `getInvalidIndex`, `save`/`load`).
- `apischain.consensus`: `ProofOfAuthority` (local: `addTransaction`; em rede, #11: `createGenesis`, `createBlock`, `vote`, `addBlock`, `sync`, `verifyChain`; `quorum`, `countSignatures`). Faz o papel do MinerPOW das aulas.
- `apischain.network`: `RemoteNodeInterface`, `RemoteNodeObject` (rede #10 e consenso #11: `connect`, `startConsensus`), `NodeListener`, `TimeoutSocketFactory`.
- `apischain.identity`: `DigitalID`, `Role`, `Credential`, `CredentialType`, `OffChainStore`.
- `apischain.transactions`: `Transaction` (abstrata e assinada), `GenesisTx`, `Authority`, `IssueCredentialTx`, `RevokeTx`.
- `apischain.service`: `ApisChain` (emitir, revogar, verificar; em rede, #12: `createGenesis`, arranque do nó, emitir sem esperar pelo bloco, `isConfirmed`, credencial completa pedida aos outros nós; no modo local cria as autoridades e a génese na primeira vez) e `ApisChainServices` (consultas à cadeia e regras dos validadores, como o DigitalIDServices do professor).
- `apischain.gui`: `LoginFrame` (Entrar com porta e endereço de um nó, Consumidor, Criar chaves, Génese; é o `main.class`) e `ApisChainGUI` (Credenciais, Verificar, Blockchain, Rede; é o `NodeListener` do nó). Cada janela é um programa com o seu nó (#12). O ecrã atualiza com `SwingUtilities.invokeLater` quando chega um bloco.
- `apischain.test`: `TesteApisChain` (génese, registos, lote, análise e certificado, rotação e assinaturas, verificação, análise alterada fora da cadeia, revogação, gravar e reabrir), `TesteIdentidade` e `TesteMerkle` (árvore, blocos com várias transações, prova de Merkle, bloco adulterado, última transação repetida; 24 verificações), `TesteRede` (18), `TesteConsenso` (três autoridades e um consumidor em rede; 31 verificações) e `TesteServicoRede` (#12: percurso de um lote com cada passo num nó e o consumidor a verificar num nó que não vota, porta livre depois de um arranque falhado, dois apicultores ao mesmo tempo, registos que não se entregam e emissor desligado; 25 verificações). `NoRede` e `NoConsenso` são nós de consola, um por processo.

Demonstração: palavra-passe das autoridades `abelha2026`; apagar a pasta `data/` antes de cada ensaio. Como arrancar os nós num e em dois computadores: `docs/guia_nos.md`. A interface não tem botão para adulterar: para mostrar a deteção de uma análise alterada, correr o `TesteApisChain` (secção 6).

Diagramas da Fase 2 em `docs/`: `diagrama_arquitetura_fase2`, `diagrama_fluxo_fase2` e `diagrama_classes_fase2` (fonte `.dot`, `.png` e `.svg`). O `docs/decisoes_fase2.md` é da versão completa e o PR #29 foi fechado sem merge (descrevia a versão completa).

Feitos fora do repositório (pelo Samuel): relatório da Fase 2 (`relatorio_fase2_v5`, PDF assinado), diapositivos do pitch (`v5`) e guião do pitch (`guiao_pitch_fase2.md`).

## O que falta para a Fase 3
O enunciado pede (secções 3.2 e 4.1): árvores de Merkle no núcleo, rede P2P entre múltiplos nós com propagação de blocos e transações, serviço de identidade a operar sobre a rede e interfaces para cada interveniente.

| Issue | O quê | Quem | Até |
|---|---|---|---|
| #33 | Árvore de Merkle: várias transações por bloco | Samuel | feita (PR #36) |
| #37 | Número de transações no hash do bloco | Samuel | feita (PR #39) |
| #10 | Rede P2P com RMI: nós, ligações, propagação | André | feita (PR #35) |
| #11 | Consenso PoA e sincronização da cadeia sobre a rede | Samuel | feita (PR #40) |
| #12 | Um processo por nó, com a sua interface e o serviço sobre a rede | André | em curso |
| #13 | Testes com vários nós e relatório final | Os dois | 7 jan |
| #14 | Preparar a defesa sem IA | Os dois | 10 jan |

O material do professor chegou a 9 dez (`Distributed_2025.zip`): a #33 e a #10 podem começar e seguem o estilo desse código. A #14 (explicar as classes da versão simples) e o plano de testes da #13 podem avançar em paralelo.

Decisões ainda por tomar (escrever aqui quando se decidirem):
- como todos os nós ficam com a mesma génese (#12): proposta em baixo, aceite pelo Samuel no #38 e feita na #12 (`ApisChain.createGenesis`, separador Génese);
- onde o consumidor vai buscar a credencial completa (#12): ao nó do emissor, pelo método remoto `getCredential(id)`, só para lotes, análises e certificados (os registos têm dados pessoais e ids seguidos). Quem pede não confia em quem responde: só aceita a credencial se o hash for o da cadeia e a assinatura for do emissor. Se nenhum nó a tiver, o resultado é NÃO FOI POSSÍVEL VERIFICAR, e não NÃO CONFIAR. Na cadeia continuam só os hashes (RGPD). Decidido com o Samuel no #42.
- ids dos lotes (#12): `LOTE-` mais os 6 primeiros carateres do DID do apicultor, para dois apicultores nunca gerarem o mesmo id. Os outros tipos têm um só emissor e continuam `AP-0001`, `APIARIO-0001`, `AN-0001` e `DOP-0001`.

### Génese comum (proposta para a #12)
Hoje cada `ApisChain` cria as três autoridades e a génese na sua pasta `data/`. Em rede isso não serve: cada autoridade tem de ter a sua chave privada só no seu computador, e todos os nós têm de ter exatamente o mesmo bloco 0.

1. **Chaves.** Cada autoridade cria a sua identidade no seu computador (`DigitalID.create`). A parte pública (os ficheiros `.id`, com nome, papel, chave pública e DID, e `.pub`, que o `DigitalID.load` também lê) é copiada para o computador da DGAV. A chave privada (`.priv`) nunca sai de onde foi criada.
2. **Génese.** A DGAV cria a `GenesisTx` com as três autoridades, assina-a e cria o bloco 0, uma só vez. O bloco 0 não precisa de votos: é a raiz de confiança e é aceite pela regra seguinte. Por isso não pode entrar pelo consenso atual, que pede 2 assinaturas em 3 e só a DGAV assina; o caminho próprio é o `ProofOfAuthority.createGenesis` (#11).
3. **Impressão digital.** O hash do bloco 0 é conhecido por todos à partida, como o bloco de génese do Bitcoin, que vem escrito no programa. Cada nó arranca com esse hash (argumento ou ficheiro `data/genesis.hash`).
4. **Nó que arranca.** Liga-se a um nó conhecido e pede-lhe a cadeia (`getBlockChain()`, #11). Só a aceita se:
   - o hash do bloco 0 for o da impressão digital **e** o bloco 0 passar no `isValid()` (comparar só o `getCurrentHash()` não chega, porque é um campo guardado: trocar as autoridades dentro do bloco 0 não o muda);
   - todos os blocos, incluindo o 0, estiverem ligados e íntegros (`isValid()`);
   - cada bloco depois do 0 tiver sido proposto e assinado por uma autoridade da génese, tiver o quórum de assinaturas das autoridades da génese (`countSignatures`) e as suas transações cumprirem as regras (`ApisChainServices.validate`).

   A mesma verificação corre ao abrir a cadeia do disco, e não só quando vem da rede. Feito na #11 (`verifyChain`): antes, ao carregar a cadeia, só se verificavam os hashes.
5. **Consumidor.** O nó do consumidor faz o mesmo, sem chaves: só lê e verifica.

O `NoConsenso` (#11) já arranca assim, com um ficheiro de cadeia por nó; só as chaves e o hash do bloco 0 estão na mesma pasta (`data/rede`), por ser um só computador.

## Plano até 11 jan (proposta)
| Quando | O quê |
|---|---|
| Já | #14: cada um explica ao outro as classes da versão simples; plano de testes da #13 |
| Já (material de 9 dez) | #33 (Merkle, até 16 dez) e #10 (rede), em paralelo |
| Depois da #10 | #11 (consenso sobre a rede, até 30 dez) e #12 (processos e interface) |
| Até 7 jan | #13: testes em um e em dois computadores, diagramas finais, relatório final |
| 8 a 10 jan | #14: alterações de treino sem IA, ensaio da demonstração, PDF assinado pelos dois |
| 11 jan | Entrega do relatório final e defesa |

## Referências
- Contexto da versão completa: `docs/CONTEXTO_versao_completa.md` (branch `versao-completa`).
- Documento de decisões da versão completa: `docs/decisoes_fase2.md`.
- Relatório da Fase 1: `Relatorio_Tecnico_Inicial_ApisChain_v4.docx`.
- Relatórios da Fase 2 em Word, com versões `relatorio_fase2_vX`.
- Enunciado: `Trabalho_pratico_ID.pdf` (pasta partilhada, `projeto/`).
