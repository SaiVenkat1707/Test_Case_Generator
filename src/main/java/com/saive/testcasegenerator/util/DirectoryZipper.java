package com.saive.testcasegenerator.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class DirectoryZipper {

    private DirectoryZipper() {}

    public static void zipDirectory(Path sourceDir, Path zipFile) throws IOException {
        if (!Files.isDirectory(sourceDir)) {
            throw new IllegalArgumentException("Not a directory: " + sourceDir);
        }
        Files.deleteIfExists(zipFile);
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipFile));
             Stream<Path> walk = Files.walk(sourceDir)) {
            Path base = sourceDir.toAbsolutePath().normalize();
            for (Path path : walk.toList()) {
                if (Files.isDirectory(path)) {
                    continue;
                }
                Path abs = path.toAbsolutePath().normalize();
                String entryName = base.relativize(abs).toString().replace('\\', '/');
                zos.putNextEntry(new ZipEntry(entryName));
                Files.copy(path, zos);
                zos.closeEntry();
            }
        }
    }
}
