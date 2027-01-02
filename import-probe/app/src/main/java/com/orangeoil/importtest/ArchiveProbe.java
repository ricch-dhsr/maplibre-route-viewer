package com.orangeoil.importtest;

import java.io.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

final class ArchiveProbe {
    static final long MAX_INPUT = 32L * 1024 * 1024;
    static final long MAX_EXPANDED = 128L * 1024 * 1024;
    static final int MAX_ENTRIES = 300;
    static String copyAndHash(InputStream input, File dest) throws Exception {
        if (input == null) throw new IOException("No attachment stream");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = input; OutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[65536]; long total = 0; int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_INPUT) throw new IOException("Attachment exceeds 32 MiB test cap");
                md.update(buf, 0, n); out.write(buf, 0, n);
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format(Locale.ROOT, "%02x", b & 255));
        return hex.toString();
    }
    static String extract(File archive, File target) throws IOException {
        String base = target.getCanonicalPath() + File.separator;
        long total = 0; int entries = 0, files = 0;
        Set<String> seen = new HashSet<>();
        StringBuilder listing = new StringBuilder();
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<? extends ZipEntry> all = zip.entries();
            while (all.hasMoreElements()) {
                ZipEntry entry = all.nextElement();
                if (++entries > MAX_ENTRIES) throw new IOException("Too many ZIP entries");
                String name = entry.getName();
                if (name.startsWith("/") || name.contains("\\") || name.contains(":"))
                    throw new IOException("Unsafe ZIP path");
                for (String part : name.split("/")) {
                    if (part.isEmpty() || part.equals(".") || part.equals("..")) throw new IOException("Unsafe ZIP path");
                }
                File out = new File(target, name);
                String canon = out.getCanonicalPath();
                if (!canon.startsWith(base) || !seen.add(canon)) throw new IOException("Unsafe or duplicate ZIP path");
                if (entry.isDirectory()) {
                    if (!out.isDirectory() && !out.mkdirs()) throw new IOException("Cannot create directory");
                    continue;
                }
                if (entry.getSize() > MAX_EXPANDED - total) throw new IOException("ZIP exceeds expanded size cap");
                if (!out.getParentFile().isDirectory() && !out.getParentFile().mkdirs()) throw new IOException("Cannot create parent");
                if (out.exists()) throw new IOException("Duplicate ZIP destination");
                CRC32 crc = new CRC32(); long count = 0;
                try (InputStream in = zip.getInputStream(entry); OutputStream dst = new FileOutputStream(out)) {
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) != -1) {
                        count += n; total += n;
                        if (total > MAX_EXPANDED) throw new IOException("ZIP exceeds expanded size cap");
                        crc.update(buf, 0, n); dst.write(buf, 0, n);
                    }
                }
                if (entry.getSize() != count || entry.getCrc() != crc.getValue()) throw new IOException("ZIP entry integrity mismatch");
                files++;
                if (files <= 25) listing.append("  ").append(name).append(" (").append(count).append(" bytes)\n");
            }
        }
        if (files == 0) throw new IOException("No files found in ZIP");
        return files + " files; " + total + " extracted bytes\n" + listing;
    }
    static void deleteTree(File file) {
        if (file == null) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
