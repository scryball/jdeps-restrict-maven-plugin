package com.example;

/**
 * Simple app using only java.base.
 *
 * This test verifies PROJECT_ONLY scope by:
 * - Having a dependency (SLF4J) that would require additional modules when analyzed
 * - Setting scope to PROJECT_ONLY so only this project's classes are analyzed
 * - Allowing only java.base
 *
 * The build should PASS because with PROJECT_ONLY scope, the SLF4J dependency
 * is not analyzed - only the project's own classes which only use java.base.
 */
public class App {
    public static void main(String[] args) {
        System.out.println("Simple app using only java.base");
    }
}
