package com.example;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class App {
    public static void main(String[] args) {
        System.out.println("Test app using java.sql");
    }

    public Connection getConnection(String url) throws SQLException {
        return DriverManager.getConnection(url);
    }
}
