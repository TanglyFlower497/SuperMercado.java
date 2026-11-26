package br.edu.ifsuldeminas.supermercado.modelo.dao;

import br.edu.ifsuldeminas.supermercado.servico.AppConfig;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * Fábrica de conexões JDBC (singleton).
 *
 * Os dados de acesso vêm de variáveis de ambiente (DB_URL, DB_USER, DB_PASSWORD),
 * configuradas no servidor (Render). Se não existirem, usa os valores padrão abaixo,
 * que servem apenas para o desenvolvimento local no NetBeans.
 */
public class ConnectionFactory {

    private static final String DB_DRIVER = "com.mysql.cj.jdbc.Driver";

    private static final String DB_URL = AppConfig.get("DB_URL",
            "jdbc:mysql://localhost:3307/supermercado?useSSL=false");
    private static final String DB_USER = AppConfig.get("DB_USER", "root");
    private static final String DB_PASSWORD = AppConfig.get("DB_PASSWORD", "1234");

    private static ConnectionFactory instance;

    private ConnectionFactory() {
        try {
            Class.forName(DB_DRIVER);
        } catch (ClassNotFoundException ex) {
            throw new RuntimeException("Driver do banco de dados não encontrado. " + ex);
        }
    }

    // Método público estático que permite o acesso à instância única da ConnectionFactory
    public static synchronized ConnectionFactory getInstance() {
        if (instance == null) {
            instance = new ConnectionFactory();
        }
        return instance;
    }

    public Connection getConnection() throws SQLException {
        return DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
    }

    // RETURN_GENERATED_KEYS recupera o último id gerado no AUTO_INCREMENT após a inserção
    public PreparedStatement getPreparedStatement(String sql) throws SQLException {
        Connection con = getConnection();
        return con.prepareStatement(sql, PreparedStatement.RETURN_GENERATED_KEYS);
    }
}
