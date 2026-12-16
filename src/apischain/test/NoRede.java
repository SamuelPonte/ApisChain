//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.test;

import apischain.identity.DigitalID;
import apischain.network.RemoteNodeInterface;
import apischain.network.RemoteNodeObject;
import apischain.service.ApisChain;
import apischain.transactions.RevokeTx;
import apischain.transactions.Transaction;
import apischain.utils.RMI;
import java.security.PrivateKey;
import java.util.Scanner;

/**
 * Um nó de consola, para experimentar a rede com vários processos (#10).
 * Até haver a interface de cada nó (#12).
 *
 * Todos os processos usam a mesma pasta data/, para terem a mesma génese
 * (arrancar o primeiro e esperar que diga "à escuta" antes dos outros).
 *
 * Uso, em três terminais na pasta do projeto:
 *   java -cp dist/ApisChain.jar apischain.test.NoRede 20101
 *   java -cp dist/ApisChain.jar apischain.test.NoRede 20102 //IP:20101/apischain
 *   java -cp dist/ApisChain.jar apischain.test.NoRede 20103 //IP:20102/apischain
 * Comandos: t (enviar uma transação de teste), r (ver a rede e as pendentes), s (sair).
 */
public class NoRede {

    public static void main(String[] args) throws Exception {
        // 1. a cadeia com a génese (criada na primeira vez, na pasta data/)
        ApisChain apis = new ApisChain("data");
        // 2. criar e publicar o nó na porta pedida
        int port = Integer.parseInt(args[0]);
        RemoteNodeObject node = new RemoteNodeObject(port, apis.getChain(), null);
        RMI.startRemoteObject(node, node.getAdress());
        // 3. ligar a outro nó, se for dado o endereço
        if (args.length > 1) {
            node.addNode((RemoteNodeInterface) RMI.getRemote(args[1]));
        }
        // 4. comandos
        DigitalID dgav = DigitalID.load(ApisChain.DGAV, apis.getKeysFolder());
        PrivateKey key = DigitalID.loadPrivateKey(ApisChain.DGAV, ApisChain.PASSWORD, apis.getKeysFolder());
        Scanner in = new Scanner(System.in);
        int n = 0;
        while (true) {
            System.out.print("t / r / s > ");
            String cmd = in.nextLine().trim();
            if (cmd.equals("t")) {
                n++;
                RevokeTx tx = new RevokeTx(dgav.getDid(), "TESTE-" + port + "-" + n, "teste da rede");
                tx.sign(key);
                node.addTransaction(tx);
            } else if (cmd.equals("r")) {
                System.out.println("Rede: " + node.getNetworkAddresses());
                for (Transaction tx : node.getTransactions()) {
                    System.out.println("  pendente: " + tx);
                }
            } else if (cmd.equals("s")) {
                RMI.stopRemoteObject(node);
                System.exit(0);
            }
        }
    }
}
