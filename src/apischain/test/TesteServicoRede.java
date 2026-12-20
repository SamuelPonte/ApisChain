//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.test;

import apischain.identity.CredentialType;
import apischain.identity.DigitalID;
import apischain.identity.Role;
import apischain.service.ApisChain;
import apischain.utils.RMI;
import java.io.File;
import java.nio.file.Files;
import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Teste de consola do serviço sobre a rede (#12): os critérios de aceitação da
 * issue, sem janelas. Cada interveniente tem o seu ApisChain em modo rede, com
 * o seu nó, a sua porta e a sua pasta (aqui no mesmo programa, em portas
 * diferentes; nas janelas é um programa por interveniente).
 *
 * Percurso: génese, registo do apicultor, apiário, lote, análise e certificado,
 * cada passo emitido num nó diferente; no fim o consumidor, num nó que não vota
 * e não tem as credenciais, verifica o lote.
 */
public class TesteServicoRede {

    // número de verificações que falharam (no fim tem de ser 0)
    private static int falhas = 0;

    // tempo máximo à espera de um bloco (o proponente da vez responde em menos de 1 s)
    private static final long ESPERA = 20000;

    private static void check(String descricao, boolean ok) {
        System.out.println("   " + (ok ? "OK     " : "FALHOU ") + descricao);
        if (!ok) {
            falhas++;
        }
    }

    public static void main(String[] args) throws Exception {
        String pasta = Files.createTempDirectory("apischain-servico").toString();
        String keys = new File(pasta, ApisChain.NETWORK_FOLDER + "/keys").getPath();

        // ------------------------------------------------------------------
        System.out.println("1. GÉNESE E NÓS DAS AUTORIDADES");
        String hash = ApisChain.createGenesis(pasta);
        check("a génese é criada uma vez e o hash do bloco 0 fica guardado", !hash.isEmpty()
                && Files.readString(new File(pasta, ApisChain.NETWORK_FOLDER + "/" + ApisChain.GENESIS_FILE).toPath())
                        .equals(hash));
        boolean segunda = false;
        try {
            ApisChain.createGenesis(pasta);
        } catch (Exception e) {
            segunda = true;
        }
        check("criar a génese uma segunda vez é recusado", segunda);

        DigitalID dgav = DigitalID.load(ApisChain.DGAV, keys);
        DigitalID lab = DigitalID.load(ApisChain.LAB, keys);
        DigitalID dop = DigitalID.load(ApisChain.DOP, keys);
        PrivateKey kDgav = DigitalID.loadPrivateKey(ApisChain.DGAV, ApisChain.PASSWORD, keys);
        PrivateKey kLab = DigitalID.loadPrivateKey(ApisChain.LAB, ApisChain.PASSWORD, keys);
        PrivateKey kDop = DigitalID.loadPrivateKey(ApisChain.DOP, ApisChain.PASSWORD, keys);

        ApisChain nDgav = new ApisChain(pasta, dgav, kDgav, 20201, "");
        String enderecoDgav = nDgav.getNode().getAdress();

        // um arranque que falha não pode deixar a porta ocupada (revisão do #42)
        String erro1 = arranqueFalhado(pasta, lab, kLab, 20202, "");
        check("um nó sem cadeia e sem endereço para se ligar é recusado", erro1 != null);
        String erro2 = arranqueFalhado(pasta, lab, kLab, 20202, RMI.getRemoteName("127.0.0.1", 20299, "apischain"));
        check("ligar a um nó que não existe falha, mas não por a porta estar ocupada",
                erro2 != null && !erro2.contains("in use"));
        ApisChain nLab = new ApisChain(pasta, lab, kLab, 20202, enderecoDgav);
        check("à terceira tentativa a mesma porta arranca o nó", nLab.getChain().getSize() == 1);
        ApisChain nDop = new ApisChain(pasta, dop, kDop, 20203, nLab.getNode().getAdress());
        check("o Laboratório e o DOP recebem o bloco 0 ao ligar-se", nLab.getChain().getSize() == 1
                && nDop.getChain().getSize() == 1);
        check("cada nó tem a sua pasta", new File(pasta, ApisChain.LAB + "/blockchain.bc").exists()
                && new File(pasta, ApisChain.DOP + "/blockchain.bc").exists());

        // ------------------------------------------------------------------
        System.out.println("\n2. APICULTOR E CONSUMIDOR (NÓS QUE NÃO VOTAM)");
        DigitalID joao = DigitalID.create("joao", Role.APICULTOR, "joao2026", keys);
        PrivateKey kJoao = DigitalID.loadPrivateKey("joao", "joao2026", keys);
        ApisChain nJoao = new ApisChain(pasta, joao, kJoao, 20204, enderecoDgav);
        ApisChain nConsumidor = new ApisChain(pasta, null, null, 20205, nDop.getNode().getAdress());
        check("todos os nós conhecem os outros quatro", nDgav.getNode().getNetworkAddresses().size() == 4
                && nConsumidor.getNode().getNetworkAddresses().size() == 4);

        // ------------------------------------------------------------------
        System.out.println("\n3. PERCURSO DE UM LOTE, CADA PASSO NUM NÓ");
        List<ApisChain> todos = List.of(nDgav, nLab, nDop, nJoao, nConsumidor);
        String ap = nDgav.issue(dgav, kDgav, CredentialType.REGISTO_APICULTOR, joao.getDid(),
                joao.getPublicKeyBase64(), Map.of("nome", "João (fictício)"));
        check("emitir em rede não espera pelo bloco: " + ap + " fica pendente", !nDgav.isConfirmed(ap));
        check("o registo do apicultor chega a todos os nós num bloco", esperar(() -> todosTem(todos, ap)));

        String apiario = nDgav.issue(dgav, kDgav, CredentialType.REGISTO_APIARIO, joao.getDid(), "",
                Map.of("local", "Serra de Tomar"));
        check("o apiário chega a todos", esperar(() -> todosTem(todos, apiario)));

        String lote = nJoao.issue(joao, kJoao, CredentialType.LOTE, apiario, "", Map.of("kg", "340"));
        check("o lote, emitido no nó do apicultor, chega a todos", esperar(() -> todosTem(todos, lote)));

        check("o id do lote leva o início do DID do apicultor: " + lote,
                lote.equals("LOTE-" + joao.getDid().substring(9, 15) + "-0001"));

        // dois apicultores emitem um lote ao mesmo tempo (revisão do #42)
        DigitalID maria = DigitalID.create("maria", Role.APICULTOR, "maria2026", keys);
        PrivateKey kMaria = DigitalID.loadPrivateKey("maria", "maria2026", keys);
        String ap2 = nDgav.issue(dgav, kDgav, CredentialType.REGISTO_APICULTOR, maria.getDid(),
                maria.getPublicKeyBase64(), Map.of("nome", "Maria (fictícia)"));
        String apiario2 = nDgav.issue(dgav, kDgav, CredentialType.REGISTO_APIARIO, maria.getDid(), "",
                Map.of("local", "Serra da Lousã"));
        check("a Maria e o apiário dela entram na cadeia", esperar(() -> todosTem(todos, ap2) && todosTem(todos, apiario2)));
        ApisChain nMaria = new ApisChain(pasta, maria, kMaria, 20206, enderecoDgav);
        List<String> lotes = Collections.synchronizedList(new ArrayList<>());
        Thread t1 = new Thread(() -> lotes.add(emitir(nJoao, joao, kJoao, apiario)));
        Thread t2 = new Thread(() -> lotes.add(emitir(nMaria, maria, kMaria, apiario2)));
        t1.start();
        t2.start();
        t1.join();
        t2.join();
        check("emitidos ao mesmo tempo, os dois lotes têm ids diferentes: " + lotes,
                lotes.size() == 2 && !lotes.contains(null) && !lotes.get(0).equals(lotes.get(1)));
        check("e os dois entram na cadeia", esperar(() -> todosTem(todos, lotes.get(0)) && todosTem(todos, lotes.get(1))));

        String analise = nLab.issue(lab, kLab, CredentialType.ANALISE_LOTE, lote, "", Map.of("humidade", "17.2%"));
        String cert = nDop.issue(dop, kDop, CredentialType.CERTIFICADO_ORIGEM, lote, "",
                Map.of("denominacao", "Mel da Serra de Tomar DOP (fictícia)"));
        check("a análise e o certificado chegam a todos", esperar(() -> todosTem(todos, analise)
                && todosTem(todos, cert)));
        check("as cadeias dos cinco nós são iguais", esperar(() -> mesmaCadeia(todos)));

        boolean recusada = false;
        try {
            nJoao.issue(joao, kJoao, CredentialType.ANALISE_LOTE, lote, "", Map.of());
        } catch (Exception e) {
            recusada = true;
        }
        check("uma transação que as regras recusam é avisada logo a quem a emite", recusada);

        // ------------------------------------------------------------------
        System.out.println("\n4. O CONSUMIDOR VERIFICA O LOTE NUM NÓ QUE NÃO VOTA");
        check("o consumidor não tem as credenciais completas (estão nos nós dos emissores)",
                nConsumidor.getOffChain().getSize() == 0);
        List<String> resultado = nConsumidor.verify(lote);
        resultado.forEach(l -> System.out.println("     " + l));
        check("pede-as aos outros nós, confirma os hashes com a cadeia e o lote é AUTÊNTICO",
                resultado.get(0).startsWith("AUTÊNTICO") && resultado.size() == 4);

        // os registos têm dados pessoais: não se entregam a outros nós (revisão do #42)
        check("getCredential não entrega registos de apicultor nem de apiário",
                nDgav.getNode().getCredential(ap) == null && nDgav.getNode().getCredential(apiario) == null);
        check("getCredential entrega lotes, análises e certificados", nJoao.getNode().getCredential(lote) != null
                && nLab.getNode().getCredential(analise) != null && nDop.getNode().getCredential(cert) != null);

        // o nó do DOP desliga-se: o certificado não está em mais nenhum nó (revisão do #42)
        nDop.getNode().stopConsensus();
        RMI.stopRemoteObject(nDop.getNode());
        List<String> semDop = nConsumidor.verify(lote);
        semDop.forEach(l -> System.out.println("     " + l));
        check("com o emissor desligado, um lote bom não aparece como falso: NÃO FOI POSSÍVEL VERIFICAR",
                semDop.get(0).startsWith("NÃO FOI POSSÍVEL VERIFICAR") && String.join("\n", semDop).contains("SEM DADOS"));

        // um nó que altera a credencial que guarda não engana o consumidor
        nLab.getOffChain().tamper(analise, "humidade", "15.0%");
        nJoao.getOffChain().tamper(lote, "kg", "999");
        List<String> alterado = nConsumidor.verify(lote);
        alterado.forEach(l -> System.out.println("     " + l));
        check("uma credencial alterada fora da cadeia é detetada (o hash não coincide), mesmo com outra por verificar",
                alterado.get(0).startsWith("NÃO CONFIAR") && String.join("\n", alterado).contains("ALTERADA"));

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
     * Tenta arrancar um nó que deve falhar.
     *
     * @return a mensagem de erro, ou null se arrancou
     */
    private static String arranqueFalhado(String pasta, DigitalID id, PrivateKey key, int porta, String ligarA) {
        try {
            new ApisChain(pasta, id, key, porta, ligarA);
            return null;
        } catch (Exception e) {
            return String.valueOf(e.getMessage()) + " " + e;
        }
    }

    /**
     * Um apicultor emite um lote (numa thread; devolve null se falhar).
     */
    private static String emitir(ApisChain no, DigitalID apicultor, PrivateKey key, String apiario) {
        try {
            return no.issue(apicultor, key, CredentialType.LOTE, apiario, "", Map.of("kg", "100"));
        } catch (Exception e) {
            System.out.println("     erro: " + e.getMessage());
            return null;
        }
    }

    /**
     * A credencial já está num bloco em todos os nós?
     */
    private static boolean todosTem(List<ApisChain> nos, String id) {
        for (ApisChain n : nos) {
            if (!n.isConfirmed(id)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Todos os nós têm o mesmo último bloco?
     */
    private static boolean mesmaCadeia(List<ApisChain> nos) {
        String ultimo = nos.get(0).getChain().getLastBlockHash();
        for (ApisChain n : nos) {
            if (!n.getChain().getLastBlockHash().equals(ultimo)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Espera até a condição ser verdadeira (ou acabar o tempo).
     */
    private static boolean esperar(BooleanSupplier condicao) throws InterruptedException {
        long fim = System.currentTimeMillis() + ESPERA;
        while (System.currentTimeMillis() < fim) {
            if (condicao.getAsBoolean()) {
                return true;
            }
            Thread.sleep(100);
        }
        return false;
    }
}
