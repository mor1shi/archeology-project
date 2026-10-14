package com.example.archeologyproject;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class db {
    private static final String URL  = "jdbc:postgresql://localhost:5432/archeology_db";
    private static final String USER = "postgres";
    private static final String PASS = "2";

    public static Connection get() throws SQLException {
        return DriverManager.getConnection(URL, USER, PASS);
    }
}