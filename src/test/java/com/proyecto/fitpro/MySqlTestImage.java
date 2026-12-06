package com.proyecto.fitpro;

import org.testcontainers.utility.DockerImageName;

public final class MySqlTestImage {
    private static final String PINNED_MYSQL =
        "mysql:8.4.13.1@sha256:dda33f32f0a2dce4cdbf3ffc3ea4db2a99d8f3fa4f22ad41986995f5b9fa46e5";

    private MySqlTestImage() {
    }

    public static DockerImageName name() {
        return DockerImageName.parse(System.getenv().getOrDefault("RITUNEX_TEST_MYSQL_IMAGE", PINNED_MYSQL))
            .asCompatibleSubstituteFor("mysql");
    }
}
