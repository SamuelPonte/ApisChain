//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.test;

import apischain.core.BlockChain;
import apischain.identity.CredentialType;
import apischain.identity.DigitalID;
import apischain.identity.Role;
import apischain.network.RemoteNodeInterface;
import apischain.network.RemoteNodeObject;
import apischain.service.ApisChain;
import apischain.transactions.IssueCredentialTx;
import apischain.transactions.RevokeTx;
import apischain.transactions.Transaction;
import apischain.utils.RMI;
import apischain.utils.SecurityUtils;
import java.nio.file.Files;
import java.rmi.Naming;
import java.security.PrivateKey;
import java.util.Map;

/**
 * Teste de consola da rede P2P (#10): três nós RMI em portas diferentes do
 * mesmo computador, dentro do mesmo programa.
 *
 * Os nós só transportam transações, por isso aqui usa-se uma RevokeTx
 * qualquer: as regras (existir a credencial, etc.) são do consenso (#11).
 */
public class TesteRede {

    // número de verificações que falharam (no fim tem de ser 0)
    private static int falhas = 0;

    private static void check(String descricao, boolean ok) {
        System.out.println("   " + (ok ? "OK     " : "FALHOU ") + descricao);
        if (!ok) {
            falhas++;
        }
    }

    public static void main(String[] args) throws Exception {
        // uma ApisChain numa pasta temporária: dá a génese e as chaves das autoridades
        String pasta = Files.createTempDirectory("apischain-rede").toString();
        ApisChain apis = new ApisChain(pasta);
        BlockChain chain = apis.getChain();
        String keys = apis.getKeysFolder();
        DigitalID dgav = DigitalID.load(ApisChain.DGAV, keys);
        PrivateKey kDgav = DigitalID.loadPrivateKey(ApisChain.DGAV, ApisChain.PASSWORD, keys);
        PrivateKey kLab = DigitalID.loadPrivateKey(ApisChain.LAB, ApisChain.PASSWORD, keys);

        // ------------------------------------------------------------------
        System.out.println("1. TRÊS NÓS EM PORTAS DIFERENTES");
        RemoteNodeObject a = startNode(20101, chain);
        RemoteNodeObject b = startNode(20102, chain);
        RemoteNodeObject c = startNode(20103, chain);
        // o B liga-se ao A e o C liga-se ao B (como no botão Ligar do professor)
        b.addNode((RemoteNodeInterface) RMI.getRemote(a.getAdress()));
        c.addNode((RemoteNodeInterface) RMI.getRemote(b.getAdress()));
        check("o A conhece o B e o C", a.getNetworkAddresses().size() == 2);
        check("o B conhece o A e o C", b.getNetworkAddresses().size() == 2);
        check("o C conhece o A e o B (o A foi-lhe dado a conhecer pelo B)", c.getNetworkAddresses().size() == 2);
        check("nenhum nó está na sua própria lista", !a.getNetworkAddresses().contains(a.getAdress())
                && !b.getNetworkAddresses().contains(b.getAdress()) && !c.getNetworkAddresses().contains(c.getAdress()));

        // ------------------------------------------------------------------
        System.out.println("\n2. PROPAGAR UMA TRANSAÇÃO");
        RevokeTx t1 = new RevokeTx(dgav.getDid(), "AP-0001", "teste 1");
        t1.sign(kDgav);
        // submetida no C, como faria um cliente ligado ao C
        remote(c).addTransaction(t1);
        check("a transação chega às pendentes do A, do B e do C",
                a.getTransactions().size() == 1 && b.getTransactions().size() == 1 && c.getTransactions().size() == 1);
        remote(a).addTransaction(t1);
        check("enviar a mesma transação outra vez não a repete", a.getTransactions().size() == 1);

        // ------------------------------------------------------------------
        System.out.println("\n3. A REDE NÃO É DE CONFIANÇA");
        RevokeTx falsa = new RevokeTx(dgav.getDid(), "AP-0002", "em nome da DGAV");
        falsa.sign(kLab);
        remote(a).addTransaction(falsa);
        check("assinada com a chave de outro: recusada em todos", a.getTransactions().size() == 1
                && b.getTransactions().size() == 1 && c.getTransactions().size() == 1);
        RevokeTx semAssinatura = new RevokeTx(dgav.getDid(), "AP-0003", "por assinar");
        remote(a).addTransaction(semAssinatura);
        check("por assinar: recusada", a.getTransactions().size() == 1);
        PrivateKey kIntruso = SecurityUtils.generateKeyPair().getPrivate();
        RevokeTx intruso = new RevokeTx("did:apis:intruso", "AP-0004", "autor desconhecido");
        intruso.sign(kIntruso);
        remote(b).addTransaction(intruso);
        check("autor que não está na cadeia: recusada", b.getTransactions().size() == 1);

        // ------------------------------------------------------------------
        System.out.println("\n4. UM NÓ DESLIGA-SE");
        String enderecoB = b.getAdress();
        RMI.stopRemoteObject(b);
        RevokeTx t2 = new RevokeTx(dgav.getDid(), "AP-0005", "teste 2");
        t2.sign(kDgav);
        boolean semErro = true;
        try {
            remote(a).addTransaction(t2);
        } catch (Exception e) {
            semErro = false;
        }
        check("o A não falha por o B estar desligado", semErro);
        check("a transação chega ao C", c.getTransactions().size() == 2);
        check("o B saiu das listas do A e do C", !a.getNetworkAddresses().contains(enderecoB)
                && !c.getNetworkAddresses().contains(enderecoB));

        // ------------------------------------------------------------------
        System.out.println("\n5. UM NÓ NOVO ENTRA");
        RemoteNodeObject d = startNode(20104, chain);
        d.addNode((RemoteNodeInterface) RMI.getRemote(a.getAdress()));
        check("o D recebe as transações pendentes que a rede já tinha", d.getTransactions().size() == 2);
        check("o D conhece o A e o C, e eles conhecem o D", d.getNetworkAddresses().size() == 2
                && a.getNetworkAddresses().contains(d.getAdress()) && c.getNetworkAddresses().contains(d.getAdress()));

        // ------------------------------------------------------------------
        System.out.println("\n6. UM AUTOR QUE SÓ ENTRA NA CADEIA DEPOIS");
        DigitalID joao = DigitalID.create("joao", Role.APICULTOR, "joao2026", keys);
        PrivateKey kJoao = DigitalID.loadPrivateKey("joao", "joao2026", keys);
        IssueCredentialTx lote = new IssueCredentialTx(joao.getDid(), "LOTE-0001", "LOTE", "APIARIO-0001", "hash", "");
        lote.sign(kJoao);
        remote(a).addTransaction(lote);
        check("o joao ainda não está registado: recusada", a.getTransactions().size() == 2);
        // a DGAV regista o joao: a chave dele passa a estar na cadeia dos nós
        apis.issue(dgav, kDgav, CredentialType.REGISTO_APICULTOR, joao.getDid(), joao.getPublicKeyBase64(),
                Map.of("nome", "Joao"));
        remote(a).addTransaction(lote);
        check("depois do registo, a mesma transação é aceite e chega a todos", a.getTransactions().size() == 3
                && c.getTransactions().size() == 3 && d.getTransactions().size() == 3);

        // ------------------------------------------------------------------
        System.out.println("\n7. UM NÓ REINICIA NO MESMO ENDEREÇO");
        // o D desliga-se e volta logo, antes de alguém dar pela falta dele: o A ainda
        // tem a referência antiga do D na lista
        RMI.stopRemoteObject(d);
        RemoteNodeObject d2 = new RemoteNodeObject(20104, chain, null);
        // o registo RMI da porta 20104 ainda existe neste programa: basta trocar o objeto
        // (num computador a sério o D2 seria outro programa e usava o startRemoteObject)
        Naming.rebind(d2.getAdress(), d2);
        d2.addNode(remote(a));
        RevokeTx t3 = new RevokeTx(dgav.getDid(), "AP-0006", "teste 3");
        t3.sign(kDgav);
        remote(a).addTransaction(t3);
        check("o A trocou a referência antiga pela nova: a transação chega ao D que reiniciou",
                d2.getTransactions().stream().anyMatch(tx -> tx.getSignature().equals(t3.getSignature())));
        check("o D continua na lista do A", a.getNetworkAddresses().contains(d2.getAdress()));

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

    /**
     * Cria e publica um nó (como o botão Start do NodeP2PGui do professor).
     */
    private static RemoteNodeObject startNode(int port, BlockChain chain) throws Exception {
        RemoteNodeObject node = new RemoteNodeObject(port, chain, null);
        RMI.startRemoteObject(node, node.getAdress());
        return node;
    }

    /**
     * Referência remota de um nó, para chamar os métodos pela rede (como um
     * cliente noutro programa) e não diretamente no objeto.
     */
    private static RemoteNodeInterface remote(RemoteNodeObject node) throws Exception {
        return (RemoteNodeInterface) RMI.getRemote(node.getAdress());
    }
}
