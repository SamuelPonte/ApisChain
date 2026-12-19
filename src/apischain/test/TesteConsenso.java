//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.test;

import apischain.consensus.ProofOfAuthority;
import apischain.core.Block;
import apischain.core.BlockChain;
import apischain.core.Vote;
import apischain.identity.DigitalID;
import apischain.identity.Role;
import apischain.network.RemoteNodeInterface;
import apischain.network.RemoteNodeObject;
import apischain.transactions.Authority;
import apischain.transactions.GenesisTx;
import apischain.transactions.IssueCredentialTx;
import apischain.transactions.Transaction;
import apischain.utils.RMI;
import apischain.utils.SecurityUtils;
import java.io.File;
import java.nio.file.Files;
import java.security.PrivateKey;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Teste de consola do consenso sobre a rede (#11): três autoridades e um
 * consumidor, cada um com a sua cadeia, o seu ficheiro e só a sua chave.
 */
public class TesteConsenso {

    // tempo limite do proponente nos testes (mais curto do que o normal)
    private static final long TIMEOUT = 1500;

    private static final String[] NOMES = {"DGAV", "Laboratorio", "Certificador-DOP"};
    private static final Role[] PAPEIS = {Role.DGAV, Role.LAB, Role.DOP};
    private static final DigitalID[] ids = new DigitalID[3];
    private static final PrivateKey[] keys = new PrivateKey[3];
    private static String pasta;
    private static String genesisHash;

    // número de verificações que falharam (no fim tem de ser 0)
    private static int falhas = 0;
    // próxima porta: num só programa não se pode voltar a usar uma porta
    private static int porta = 20201;
    // próximo número de credencial
    private static int numero = 1;

    private static void check(String descricao, boolean ok) {
        System.out.println("   " + (ok ? "OK     " : "FALHOU ") + descricao);
        if (!ok) {
            falhas++;
        }
    }

    public static void main(String[] args) throws Exception {
        pasta = Files.createTempDirectory("apischain-consenso").toString();
        for (int i = 0; i < 3; i++) {
            ids[i] = DigitalID.create(NOMES[i], PAPEIS[i], "abelha2026", pasta);
            keys[i] = DigitalID.loadPrivateKey(NOMES[i], "abelha2026", pasta);
        }

        // ------------------------------------------------------------------
        System.out.println("1. GÉNESE COMUM E SINCRONIZAÇÃO");
        ProofOfAuthority poaDgav = new ProofOfAuthority(ficheiro(0));
        poaDgav.addAuthorityKey(ids[0].getDid(), keys[0]);
        GenesisTx genese = genesis(0);
        Block bloco0 = poaDgav.createGenesis(genese);
        genesisHash = bloco0.getCurrentHash();
        check("a DGAV cria o bloco 0 só com a sua chave", poaDgav.getChain().getSize() == 1 && bloco0.isValid());
        check("não se cria um segundo bloco 0", recusa(() -> poaDgav.createGenesis(genese)));
        RemoteNodeObject a = start(poaDgav);
        RemoteNodeObject b = start(consenso(1));
        RemoteNodeObject c = start(consenso(2));
        // o consumidor não tem chave nenhuma
        RemoteNodeObject d = start(new ProofOfAuthority(new File(pasta, "consumidor.bc").getPath(), genesisHash));
        b.connect(a.getAdress());
        c.connect(b.getAdress());
        d.connect(c.getAdress());
        check("os outros nós arrancam vazios e recebem o bloco 0", iguais(1, a, b, c, d));
        a.startConsensus(TIMEOUT);
        b.startConsensus(TIMEOUT);
        c.startConsensus(TIMEOUT);

        // ------------------------------------------------------------------
        System.out.println("\n2. UMA TRANSAÇÃO SUBMETIDA NO CONSUMIDOR ENTRA EM TODOS");
        remote(d).addTransaction(apiario());
        check("entra um bloco nas quatro cadeias", espera(2, a, b, c, d));
        Block bloco1 = a.getBlockChain().get(1);
        check("foi proposto pela autoridade da vez (bloco 1: Laboratório)",
                bloco1.getValidator().equals(ids[1].getDid()));
        check("tem as três assinaturas", ProofOfAuthority.countSignatures(bloco1, genese.getAuthorities()) == 3);
        check("as transações do bloco saem das pendentes de todos", a.getTransactions().isEmpty()
                && b.getTransactions().isEmpty() && c.getTransactions().isEmpty() && d.getTransactions().isEmpty());
        remote(a).addBlock(bloco1);
        check("receber outra vez o mesmo bloco não faz nada", iguais(2, a, b, c, d));

        // ------------------------------------------------------------------
        System.out.println("\n3. O PROPONENTE DA VEZ ESTÁ DESLIGADO");
        // o bloco 2 é do DOP (nó C)
        stop(c);
        remote(a).addTransaction(apiario());
        check("com uma autoridade desligada continuam a entrar blocos", espera(3, a, b, d));
        check("passou a vez à seguinte (bloco 2: DGAV)",
                a.getBlockChain().get(2).getValidator().equals(ids[0].getDid()));
        stop(b);
        remote(a).addTransaction(apiario());
        Thread.sleep(TIMEOUT * 4);
        check("com duas desligadas não entra nenhum", a.getBlockChain().getSize() == 3);

        // ------------------------------------------------------------------
        System.out.println("\n4. UM NÓ VOLTA A LIGAR-SE");
        // abre a cadeia que tinha no disco (2 blocos) e recebe o que lhe falta
        RemoteNodeObject c2 = start(consenso(2));
        check("o DOP reabre com a cadeia antiga do disco", c2.getBlockChain().getSize() == 2);
        c2.connect(a.getAdress());
        check("ao ligar-se fica com a cadeia dos outros", c2.getBlockChain().getSize() >= 3
                && c2.getBlockChain().get(2).getCurrentHash().equals(a.getBlockChain().get(2).getCurrentHash()));
        c2.startConsensus(TIMEOUT);
        check("já há duas autoridades: a transação que esperava entra", espera(4, a, c2, d));
        RemoteNodeObject b2 = start(consenso(1));
        b2.connect(d.getAdress());
        check("o Laboratório também recupera, ligado pelo consumidor", iguais(4, a, b2, c2, d));

        // ------------------------------------------------------------------
        System.out.println("\n5. O PROPONENTE CAI DEPOIS DE RECEBER UM VOTO");
        // o bloco 4 é do Laboratório: propõe, recebe o voto da DGAV e cai antes de enviar o bloco
        stop(c2);
        ProofOfAuthority poaLab = consenso(1);
        Block meio = poaLab.createBlock(List.of(apiario()));
        stop(b2);
        Vote voto = remote(a).vote(meio);
        check("a DGAV vota", voto != null && voto.getValidator().equals(ids[0].getDid()));
        check("pedir outra vez o mesmo voto dá a mesma assinatura",
                remote(a).vote(meio).getSignature().equals(voto.getSignature()));
        check("quem votou acaba o bloco e envia-o", espera(5, a, d)
                && d.getBlockChain().get(4).getCurrentHash().equals(meio.getCurrentHash()));

        // ------------------------------------------------------------------
        System.out.println("\n6. NO MÁXIMO UMA ASSINATURA POR ÍNDICE");
        a.stopConsensus();
        ProofOfAuthority lab = consenso(1);
        lab.sync(a.getBlockChain());
        ProofOfAuthority dop = consenso(2);
        dop.sync(a.getBlockChain());
        Block doDop = dop.createBlock(List.of(apiario()));
        Block daDgav = poaDgav.createBlock(List.of(apiario()));
        check("o Laboratório vota no bloco do DOP", lab.vote(doDop) != null);
        check("e recusa o da DGAV, com o mesmo índice", recusa(() -> lab.vote(daDgav)));
        check("quem propôs também não vota noutro", recusa(() -> poaDgav.vote(doDop)));
        check("depois de reiniciar continua a recusar", recusa(() -> consenso(1).vote(daDgav)));

        // ------------------------------------------------------------------
        System.out.println("\n7. A REDE NÃO É DE CONFIANÇA");
        int antes = d.getBlockChain().getSize();
        remote(d).addBlock(daDgav);
        check("um bloco só com a assinatura do proponente é recusado", d.getBlockChain().getSize() == antes);
        // um desconhecido propõe e duas autoridades assinam: 2 assinaturas, mas o proponente não é autoridade
        Block estranho = new Block(antes, d.getBlockChain().getLastBlockHash(),
                List.of(apiario().toBase64()), "did:apis:estranho");
        votar(estranho, 0, 1);
        check("o countSignatures conta 2 num bloco de um desconhecido",
                ProofOfAuthority.countSignatures(estranho, genese.getAuthorities()) == 2);
        remote(d).addBlock(estranho);
        check("mas o bloco é recusado", d.getBlockChain().getSize() == antes);
        // com quórum, mas com uma transação contra as regras (o Laboratório não emite apiários)
        IssueCredentialTx contraRegras = new IssueCredentialTx(ids[1].getDid(), "APIARIO-9999", "REGISTO_APIARIO",
                "x", "hash", "");
        contraRegras.sign(keys[1]);
        Block mau = bloco(antes, d.getBlockChain().getLastBlockHash(), contraRegras, 1);
        votar(mau, 0);
        remote(d).addBlock(mau);
        check("um bloco com quórum mas contra as regras é recusado", d.getBlockChain().getSize() == antes);

        BlockChain semVotos = copia(a.getBlockChain());
        semVotos.add(bloco(antes, semVotos.getLastBlockHash(), apiario(), 2));
        ProofOfAuthority novo = new ProofOfAuthority(new File(pasta, "novo.bc").getPath(), genesisHash);
        check("uma cadeia com um bloco sem quórum é toda recusada",
                recusa(() -> novo.sync(semVotos)) && novo.getChain().getSize() == 0);
        ProofOfAuthority outraRede = new ProofOfAuthority(new File(pasta, "outra.bc").getPath(), "outro hash");
        check("uma cadeia com outra génese é recusada", recusa(() -> outraRede.sync(a.getBlockChain())));

        // trocar as autoridades dentro do bloco 0: o hash guardado continua igual
        ProofOfAuthority.verifyChain(a.getBlockChain(), genesisHash);
        a.getBlockChain().save(new File(pasta, "falsa.bc").getPath());
        BlockChain falsa = new BlockChain();
        falsa.load(new File(pasta, "falsa.bc").getPath());
        falsa.get(0).tamper(0, genesis(1).toBase64());
        check("trocar as autoridades no bloco 0 não muda o hash guardado, mas é recusado",
                falsa.get(0).getCurrentHash().equals(genesisHash) && recusa(() -> novo.sync(falsa)));
        falsa.save(new File(pasta, "falsa.bc").getPath());
        check("a mesma verificação corre ao abrir a cadeia do disco",
                recusa(() -> new ProofOfAuthority(new File(pasta, "falsa.bc").getPath(), genesisHash)));
        check("a cadeia verdadeira aceita-se", novo.sync(a.getBlockChain()).size() == antes);

        // ------------------------------------------------------------------
        System.out.println();
        if (falhas == 0) {
            System.out.println("TODAS AS VERIFICAÇÕES PASSARAM");
        } else {
            System.out.println(falhas + " VERIFICAÇÕES FALHARAM");
        }
        // as threads do RMI ficam à espera de chamadas: é preciso terminar o programa
        System.exit(falhas == 0 ? 0 : 1);
    }

    //::::::::::::::::::::::::: N Ó S :::::::::::::::::::::::::

    /**
     * Ficheiro da cadeia de uma autoridade.
     */
    private static String ficheiro(int i) {
        return new File(pasta, NOMES[i] + ".bc").getPath();
    }

    /**
     * Consenso de uma autoridade, só com a sua chave (abre o que tiver no disco).
     */
    private static ProofOfAuthority consenso(int i) throws Exception {
        ProofOfAuthority poa = new ProofOfAuthority(ficheiro(i), genesisHash);
        poa.addAuthorityKey(ids[i].getDid(), keys[i]);
        return poa;
    }

    private static RemoteNodeObject start(ProofOfAuthority poa) throws Exception {
        RemoteNodeObject node = new RemoteNodeObject(porta++, poa, null);
        RMI.startRemoteObject(node, node.getAdress());
        return node;
    }

    private static void stop(RemoteNodeObject node) throws Exception {
        node.stopConsensus();
        RMI.stopRemoteObject(node);
    }

    private static RemoteNodeInterface remote(RemoteNodeObject node) throws Exception {
        return (RemoteNodeInterface) RMI.getRemote(node.getAdress());
    }

    /**
     * As cadeias têm todas este tamanho e o mesmo último bloco?
     */
    private static boolean iguais(int tamanho, RemoteNodeObject... nodes) throws Exception {
        for (RemoteNodeObject n : nodes) {
            if (n.getBlockChain().getSize() != tamanho || !n.getBlockChain().getLastBlockHash()
                    .equals(nodes[0].getBlockChain().getLastBlockHash())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Espera que as cadeias cheguem a um tamanho (no máximo 15 segundos).
     */
    private static boolean espera(int tamanho, RemoteNodeObject... nodes) throws Exception {
        for (int i = 0; i < 150 && !iguais(tamanho, nodes); i++) {
            Thread.sleep(100);
        }
        return iguais(tamanho, nodes);
    }

    //::::::::::::::::::: T R A N S A Ç Õ E S   E   B L O C O S :::::::::::::::::::

    private static GenesisTx genesis(int autor) throws Exception {
        // as autoridades começam no autor: genesis(1) declara outra ordem
        GenesisTx tx = new GenesisTx(ids[autor].getDid(), List.of(autoridade(autor),
                autoridade((autor + 1) % 3), autoridade((autor + 2) % 3)));
        tx.sign(keys[autor]);
        return tx;
    }

    private static Authority autoridade(int i) {
        return new Authority(ids[i].getDid(), PAPEIS[i].name(), ids[i].getPublicKeyBase64());
    }

    /**
     * Registo de um apiário novo, assinado pela DGAV.
     */
    private static Transaction apiario() throws Exception {
        String id = String.format("APIARIO-%04d", numero++);
        IssueCredentialTx tx = new IssueCredentialTx(ids[0].getDid(), id, "REGISTO_APIARIO", "did:apis:joao",
                SecurityUtils.getHash(id), "");
        tx.sign(keys[0]);
        return tx;
    }

    /**
     * Bloco feito à mão e assinado por uma autoridade (sem passar pelo consenso).
     */
    private static Block bloco(int index, String previous, Transaction tx, int proponente) throws Exception {
        Block block = new Block(index, previous, List.of(tx.toBase64()), ids[proponente].getDid());
        block.setSignature(SecurityUtils.sign(block.getCurrentHash(), keys[proponente]));
        return block;
    }

    private static void votar(Block block, int... autoridades) throws Exception {
        for (int i : autoridades) {
            block.addVote(new Vote(ids[i].getDid(), SecurityUtils.sign(block.getCurrentHash(), keys[i])));
        }
    }

    private static BlockChain copia(BlockChain chain) {
        BlockChain nova = new BlockChain();
        for (Block block : chain.getChain()) {
            nova.add(block);
        }
        return nova;
    }

    private static boolean recusa(Callable<?> acao) {
        try {
            acao.call();
            return false;
        } catch (Exception e) {
            return true;
        }
    }
}
