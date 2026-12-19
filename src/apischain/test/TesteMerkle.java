//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.test;

import apischain.consensus.ProofOfAuthority;
import apischain.core.Block;
import apischain.core.BlockChain;
import apischain.core.MerkleTree;
import apischain.identity.DigitalID;
import apischain.identity.Role;
import apischain.service.ApisChain;
import apischain.service.ApisChainServices;
import apischain.transactions.IssueCredentialTx;
import apischain.transactions.Transaction;
import apischain.utils.SecurityUtils;
import java.io.File;
import java.nio.file.Files;
import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.List;

/**
 * Teste de consola da árvore de Merkle (#33): a árvore sozinha e os blocos
 * com várias transações.
 *
 * Usa uma pasta temporária, para não mexer na pasta data/ do projeto.
 */
public class TesteMerkle {

    // número de verificações que falharam (no fim tem de ser 0)
    private static int falhas = 0;

    private static void check(String descricao, boolean ok) {
        System.out.println("   " + (ok ? "OK     " : "FALHOU ") + descricao);
        if (!ok) {
            falhas++;
        }
    }

    public static void main(String[] args) throws Exception {
        // ------------------------------------------------------------------
        System.out.println("1. A ÁRVORE DE MERKLE");
        boolean provas = true;
        boolean validas = true;
        for (int n = 1; n <= 7; n++) {
            List<String> dados = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                dados.add("transação " + i);
            }
            MerkleTree tree = new MerkleTree(dados);
            validas &= tree.isValid();
            for (String d : dados) {
                List<String> prova = tree.getProof(d);
                provas &= MerkleTree.isProofValid(d, prova) && prova.get(prova.size() - 1).equals(tree.getRoot());
            }
        }
        check("de 1 a 7 elementos, a árvore está íntegra (isValid)", validas);
        check("de 1 a 7 elementos, a prova de cada elemento verifica (também o último de um nível ímpar)", provas);

        List<String> tres = List.of("a", "b", "c");
        MerkleTree arvore = new MerkleTree(tres);
        check("a raiz de 3 elementos é hash(hash(ha + hb) + hash(hc + hc))",
                arvore.getRoot().equals(h(h(h("a") + h("b")) + h(h("c") + h("c")))));
        check("mudar um elemento muda a raiz",
                !new MerkleTree(List.of("a", "b", "X")).getRoot().equals(arvore.getRoot()));
        check("trocar a ordem dos elementos muda a raiz",
                !new MerkleTree(List.of("b", "a", "c")).getRoot().equals(arvore.getRoot()));
        check("um elemento que não está na árvore tem prova vazia e não verifica",
                arvore.getProof("z").isEmpty() && !MerkleTree.isProofValid("z", arvore.getProof("z")));
        List<String> provaB = arvore.getProof("b");
        check("a prova de \"b\" não serve para \"z\"", !MerkleTree.isProofValid("z", provaB));
        check("uma árvore sem elementos tem raiz vazia", new MerkleTree(new ArrayList<>()).getRoot().isEmpty());
        // simular uma árvore adulterada: trocar uma folha
        arvore.getHashTree().get(arvore.getHashTree().size() - 1).set(1, h("outro"));
        check("uma árvore com uma folha trocada deixa de estar íntegra", !arvore.isValid());

        // ------------------------------------------------------------------
        System.out.println("\n2. BLOCOS COM VÁRIAS TRANSAÇÕES");
        String pasta = Files.createTempDirectory("apischain").toString();
        new ApisChain(pasta); // cria as autoridades e a génese
        String keys = new File(pasta, "keys").getPath();
        DigitalID dgav = DigitalID.load(ApisChain.DGAV, keys);
        PrivateKey kDgav = DigitalID.loadPrivateKey(ApisChain.DGAV, ApisChain.PASSWORD, keys);
        DigitalID manuel = DigitalID.create("Manuel", Role.APICULTOR, "mel123", keys);
        PrivateKey kManuel = DigitalID.loadPrivateKey("Manuel", "mel123", keys);
        // um consenso com as chaves das três autoridades, sobre a cadeia da pasta
        String ficheiro = new File(pasta, "blockchain.bc").getPath();
        ProofOfAuthority poa = new ProofOfAuthority(ficheiro);
        for (String nome : List.of(ApisChain.DGAV, ApisChain.LAB, ApisChain.DOP)) {
            poa.addAuthorityKey(DigitalID.load(nome, keys).getDid(),
                    DigitalID.loadPrivateKey(nome, ApisChain.PASSWORD, keys));
        }
        BlockChain chain = poa.getChain();

        // registo do Manuel, apiário, lote do Manuel e um apiário repetido, tudo no mesmo bloco
        Transaction registo = tx(dgav, kDgav, "AP-0001", "REGISTO_APICULTOR", manuel.getDid(), manuel.getPublicKeyBase64());
        Transaction apiario = tx(dgav, kDgav, "APR-0001", "REGISTO_APIARIO", manuel.getDid(), "");
        Transaction lote = tx(manuel, kManuel, "LOTE-0001", "LOTE", "APR-0001", "");
        Transaction repetido = tx(dgav, kDgav, "APR-0001", "REGISTO_APIARIO", manuel.getDid(), "");
        Block bloco = poa.addTransactions(List.of(registo, apiario, lote, repetido));
        check("o bloco #" + bloco.getIndex() + " tem 3 transações: " + bloco, bloco.getTransactions().size() == 3);
        check("o lote do Manuel entra no mesmo bloco que o registo dele (verificado contra o bloco provisório)",
                bloco.getTransactions().contains(lote.toBase64()));
        check("o apiário com id repetido fica de fora", !bloco.getTransactions().contains(repetido.toBase64()));
        check("o bloco tem as assinaturas das 3 autoridades",
                ProofOfAuthority.countSignatures(bloco, ApisChainServices.getAuthorities(chain)) == 3);
        check("a raiz guardada é a raiz das transações do bloco",
                bloco.getMerkleRoot().equals(new MerkleTree(bloco.getTransactions()).getRoot()));
        check("a cadeia lê as 4 transações (génese + 3)", ApisChainServices.getTransactions(chain).size() == 4);
        check("o Manuel tem o papel APICULTOR", "APICULTOR".equals(ApisChainServices.getRole(manuel.getDid(), chain)));
        check("um bloco só com transações recusadas não entra", recusa(() -> poa.addTransactions(List.of(repetido))));

        // ------------------------------------------------------------------
        System.out.println("\n3. PROVA DE MERKLE DE UMA TRANSAÇÃO NO BLOCO");
        List<String> prova = bloco.getMerkleProof(lote.toBase64());
        check("a prova do lote verifica e acaba na raiz do bloco (" + prova.size() + " hashes)",
                MerkleTree.isProofValid(lote.toBase64(), prova) && prova.get(prova.size() - 1).equals(bloco.getMerkleRoot()));
        check("uma transação que não está no bloco não tem prova", bloco.getMerkleProof(repetido.toBase64()).isEmpty());

        // ------------------------------------------------------------------
        System.out.println("\n4. GRAVAR, REABRIR E ADULTERAR");
        ProofOfAuthority reaberto = new ProofOfAuthority(ficheiro);
        check("a cadeia gravada volta a abrir íntegra (" + reaberto.getChain().getSize() + " blocos)",
                reaberto.getChain().getSize() == chain.getSize() && reaberto.getChain().isValid());
        Block noDisco = reaberto.getChain().get(bloco.getIndex());
        noDisco.tamper(1, tx(dgav, kDgav, "APR-0002", "REGISTO_APIARIO", manuel.getDid(), "").toBase64());
        check("trocar uma transação dentro do bloco muda a raiz e o bloco deixa de ser válido", !noDisco.isValid());
        check("getInvalidIndex aponta para esse bloco (#" + bloco.getIndex() + ")",
                reaberto.getChain().getInvalidIndex() == bloco.getIndex());

        // ------------------------------------------------------------------
        System.out.println("\n5. REPETIR A ÚLTIMA TRANSAÇÃO DE UM BLOCO (#37)");
        BlockChain repetida = new ProofOfAuthority(ficheiro).getChain();
        Block comRepetida = repetida.get(bloco.getIndex());
        comRepetida.tamper(3, comRepetida.getTransactions().get(2));
        // o último hash de um nível ímpar junta-se consigo próprio: [a, b, c] e [a, b, c, c] têm a mesma raiz
        check("a raiz de Merkle das 4 transações é igual à das 3: sozinha não apanha a repetição",
                comRepetida.getTransactions().size() == 4
                && new MerkleTree(comRepetida.getTransactions()).getRoot().equals(comRepetida.getMerkleRoot()));
        check("o número de transações está no hash: getInvalidIndex aponta para o bloco #" + bloco.getIndex(),
                repetida.getInvalidIndex() == bloco.getIndex());

        // ------------------------------------------------------------------
        System.out.println();
        if (falhas == 0) {
            System.out.println("TODAS AS VERIFICAÇÕES PASSARAM");
        } else {
            System.out.println(falhas + " VERIFICAÇÕES FALHARAM");
            System.exit(1);
        }
    }

    /**
     * Transação de emissão assinada pelo emissor (o hash da credencial é inventado:
     * aqui só interessa a cadeia).
     */
    private static Transaction tx(DigitalID autor, PrivateKey chave, String id, String tipo, String titular,
            String chaveTitular) throws Exception {
        IssueCredentialTx t = new IssueCredentialTx(autor.getDid(), id, tipo, titular,
                SecurityUtils.getHash(id), chaveTitular);
        t.sign(chave);
        return t;
    }

    private static String h(String data) {
        return MerkleTree.getHashValue(data);
    }

    private interface Codigo {
        void run() throws Exception;
    }

    /**
     * @return true se o código lançar uma exceção (a operação foi recusada)
     */
    private static boolean recusa(Codigo codigo) {
        try {
            codigo.run();
            return false;
        } catch (Exception e) {
            System.out.println("      recusado: " + e.getMessage());
            return true;
        }
    }
}
