//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::  Copiado de utils.RMI do Distributed_2025 (Prof. António Manso)        ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.utils;

import java.net.InetAddress;
import java.net.MalformedURLException;
import java.net.UnknownHostException;
import java.rmi.Naming;
import java.rmi.NotBoundException;
import java.rmi.Remote;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Funções para publicar e obter objetos remotos RMI.
 *
 * Um objeto remoto tem um endereço no formato //host:porta/nome. O servidor
 * cria um registo RMI na porta e associa o objeto ao nome; o cliente pede ao
 * registo o objeto com esse nome e recebe uma referência (stub) com a qual
 * chama os métodos como se o objeto fosse local.
 *
 * Alterações face ao original: comentários em português e retirados os
 * métodos que a ApisChain não usa (getAdressServer, getAdressObjectName,
 * getAdressPort). Os registos criados ficam guardados para se poderem fechar
 * (stopRegistry): sem isso, depois de um arranque falhado, a porta ficava
 * ocupada até o programa terminar (#12).
 */
public class RMI {

    // registos RMI criados por este programa, pela porta
    private static final Map<Integer, Registry> REGISTRIES = new ConcurrentHashMap<>();

    /**
     * Endereço RMI de um objeto remoto neste computador.
     *
     * @param port porta onde o objeto recebe chamadas
     * @param objectName nome do objeto
     * @return endereço //host:porta/nome
     * @throws UnknownHostException se não se conseguir saber o endereço local
     */
    public static String getRemoteName(int port, String objectName) throws UnknownHostException {
        // endereço IP deste computador
        return getRemoteName(InetAddress.getLocalHost().getHostAddress(), port, objectName);
    }

    /**
     * Endereço RMI de um objeto remoto.
     *
     * @param host nome ou IP do computador
     * @param port porta
     * @param objectName nome do objeto
     * @return endereço //host:porta/nome
     */
    public static String getRemoteName(String host, int port, String objectName) {
        return String.format("//%s:%d/%s", host, port, objectName);
    }

    /**
     * Publica um objeto remoto neste computador.
     *
     * @param remote objeto remoto
     * @param port porta
     * @param objectName nome do objeto
     * @throws RemoteException se a porta já estiver ocupada
     * @throws UnknownHostException se não se conseguir saber o endereço local
     * @throws MalformedURLException se o endereço estiver mal formado
     */
    public static void startRemoteObject(Remote remote, int port, String objectName)
            throws RemoteException, UnknownHostException, MalformedURLException {
        startRemoteObject(remote, getRemoteName(port, objectName));
    }

    /**
     * Publica um objeto remoto num endereço //host:porta/nome.
     *
     * @param remote objeto remoto
     * @param address endereço do objeto
     * @throws RemoteException se a porta já estiver ocupada
     * @throws UnknownHostException se não se conseguir saber o endereço local
     * @throws MalformedURLException se o endereço estiver mal formado
     */
    public static void startRemoteObject(Remote remote, String address)
            throws RemoteException, UnknownHostException, MalformedURLException {
        // 1. tirar a porta do endereço (entre o ":" e a última "/")
        String port = address.substring(address.indexOf(":") + 1, address.lastIndexOf("/"));
        // 2. criar o registo RMI nessa porta (e guardá-lo, para o poder fechar)
        REGISTRIES.put(Integer.parseInt(port), LocateRegistry.createRegistry(Integer.parseInt(port)));
        // 3. associar o objeto ao endereço
        Naming.rebind(address, remote);
        System.out.println("Objeto remoto " + address + " disponível");
    }

    /**
     * Obtém um objeto remoto.
     *
     * @param host nome ou IP do computador
     * @param port porta
     * @param objectName nome do objeto
     * @return referência para o objeto remoto
     * @throws NotBoundException se não houver objeto com esse nome
     * @throws MalformedURLException se o endereço estiver mal formado
     * @throws RemoteException se não for possível ligar
     */
    public static Remote getRemote(String host, int port, String objectName)
            throws NotBoundException, MalformedURLException, RemoteException {
        return Naming.lookup(getRemoteName(host, port, objectName));
    }

    /**
     * Obtém um objeto remoto pelo endereço //host:porta/nome.
     *
     * @param address endereço do objeto
     * @return referência para o objeto remoto
     * @throws NotBoundException se não houver objeto com esse nome
     * @throws MalformedURLException se o endereço estiver mal formado
     * @throws RemoteException se não for possível ligar
     */
    public static Remote getRemote(String address)
            throws NotBoundException, MalformedURLException, RemoteException {
        return Naming.lookup(address);
    }

    /**
     * Deixa de publicar um objeto remoto (o nó sai da rede).
     *
     * @param remote objeto remoto
     * @throws RemoteException se o objeto não estiver publicado
     */
    public static void stopRemoteObject(Remote remote) throws RemoteException {
        UnicastRemoteObject.unexportObject(remote, true);
    }

    /**
     * Fecha o registo RMI que este programa criou numa porta, para a porta
     * poder voltar a ser usada.
     *
     * @param port porta do registo
     */
    public static void stopRegistry(int port) {
        Registry registry = REGISTRIES.remove(port);
        if (registry != null) {
            try {
                UnicastRemoteObject.unexportObject(registry, true);
            } catch (RemoteException ex) {
                // já não estava publicado
            }
        }
    }
}
