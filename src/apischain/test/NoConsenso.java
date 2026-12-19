//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.test;

import apischain.consensus.ProofOfAuthority;
import apischain.core.Block;
import apischain.identity.CredentialType;
import apischain.identity.DigitalID;
import apischain.identity.Role;
import apischain.network.RemoteNodeObject;
import apischain.service.ApisChain;
import apischain.transactions.Authority;
import apischain.transactions.GenesisTx;
import apischain.transactions.IssueCredentialTx;
import apischain.utils.RMI;
import apischain.utils.SecurityUtils;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PrivateKey;
import java.util.List;
import java.util.Scanner;

/**
 * Um nó de consola com consenso (#11), para experimentar com um processo por
 * autoridade, cada um só com a sua chave. Até haver a interface de cada nó (#12).
 *
 * Uso, na pasta do projeto. Primeiro, uma só vez, criar as chaves e o bloco 0:
 *   java -cp dist/ApisChain.jar apischain.test.NoConsenso genese
 * Depois, um terminal por autoridade (o endereço é o que o primeiro escreve):
 *   java -cp dist/ApisChain.jar apischain.test.NoConsenso 20101 DGAV
 *   java -cp dist/ApisChain.jar apischain.test.NoConsenso 20102 Laboratorio //IP:20101/apischain
 *   java -cp dist/ApisChain.jar apischain.test.NoConsenso 20103 Certificador-DOP //IP:20101/apischain
 * Comandos: t (emitir uma credencial de teste), c (ver a cadeia e a rede), s (sair).
 */
public class NoConsenso {

    // pasta dos dados destes nós (à parte da que a aplicação local usa)
    private static final String FOLDER = "data/rede";
    private static final String KEYS = FOLDER + "/keys";
    private static final Path GENESIS_HASH = Path.of(FOLDER, "genesis.hash");

    public static void main(String[] args) throws Exception {
        if (args[0].equals("genese")) {
            createGenesis();
            return;
        }
        // 1. a identidade deste nó: só se abre a chave desta autoridade
        int port = Integer.parseInt(args[0]);
        DigitalID me = DigitalID.load(args[1], KEYS);
        PrivateKey key = DigitalID.loadPrivateKey(args[1], ApisChain.PASSWORD, KEYS);
        // 2. a cadeia deste nó; o hash do bloco 0 é conhecido à partida
        ProofOfAuthority poa = new ProofOfAuthority(chainFile(args[1]), Files.readString(GENESIS_HASH));
        poa.addAuthorityKey(me.getDid(), key);
        // 3. publicar o nó, ligar a outro (se for dado o endereço) e começar a propor blocos
        RemoteNodeObject node = new RemoteNodeObject(port, poa, null);
        RMI.startRemoteObject(node, node.getAdress());
        if (args.length > 2) {
            node.connect(args[2]);
        }
        node.startConsensus(RemoteNodeObject.TIMEOUT);
        // 4. comandos
        Scanner in = new Scanner(System.in);
        while (in.hasNextLine()) {
            String cmd = in.nextLine().trim();
            if (cmd.equals("t")) {
                node.addTransaction(createTest(me, key));
            } else if (cmd.equals("c")) {
                System.out.println("Rede: " + node.getNetworkAddresses());
                System.out.println("Pendentes: " + node.getTransactions().size());
                System.out.println(poa.getChain());
            } else if (cmd.equals("s")) {
                break;
            }
        }
        System.exit(0);
    }

    private static String chainFile(String name) {
        return new File(FOLDER, name + ".bc").getPath();
    }

    /**
     * Cria as chaves das três autoridades e o bloco 0, que a DGAV assina. Num
     * sistema real cada autoridade cria a sua chave no seu computador.
     */
    private static void createGenesis() throws Exception {
        DigitalID dgav = DigitalID.create(ApisChain.DGAV, Role.DGAV, ApisChain.PASSWORD, KEYS);
        DigitalID lab = DigitalID.create(ApisChain.LAB, Role.LAB, ApisChain.PASSWORD, KEYS);
        DigitalID dop = DigitalID.create(ApisChain.DOP, Role.DOP, ApisChain.PASSWORD, KEYS);
        PrivateKey key = DigitalID.loadPrivateKey(ApisChain.DGAV, ApisChain.PASSWORD, KEYS);
        GenesisTx tx = new GenesisTx(dgav.getDid(), List.of(
                new Authority(dgav.getDid(), "DGAV", dgav.getPublicKeyBase64()),
                new Authority(lab.getDid(), "LAB", lab.getPublicKeyBase64()),
                new Authority(dop.getDid(), "DOP", dop.getPublicKeyBase64())));
        tx.sign(key);
        ProofOfAuthority poa = new ProofOfAuthority(chainFile(ApisChain.DGAV));
        poa.addAuthorityKey(dgav.getDid(), key);
        Block block = poa.createGenesis(tx);
        Files.writeString(GENESIS_HASH, block.getCurrentHash());
        System.out.println("Bloco 0 criado: " + block.getCurrentHash());
    }

    /**
     * Uma credencial do tipo que esta autoridade pode emitir.
     */
    private static IssueCredentialTx createTest(DigitalID me, PrivateKey key) throws Exception {
        CredentialType type;
        switch (me.getRole()) {
            case DGAV:
                type = CredentialType.REGISTO_APIARIO;
                break;
            case LAB:
                type = CredentialType.ANALISE_LOTE;
                break;
            default:
                type = CredentialType.CERTIFICADO_ORIGEM;
                break;
        }
        // o id leva a hora para ser diferente em todos os nós
        String id = "TESTE-" + me.getRole() + "-" + System.currentTimeMillis();
        IssueCredentialTx tx = new IssueCredentialTx(me.getDid(), id, type.name(), "TESTE",
                SecurityUtils.getHash(id), "");
        tx.sign(key);
        return tx;
    }
}
