package com.orangeoil.importtest;
import java.io.*;
import java.nio.file.*;
class ProbeTest {
    public static void main(String[] args) throws Exception {
        File f = new File(args[0]);
        File tmp = Files.createTempDirectory("probe-test").toFile();
        try {
            String a = ArchiveProbe.copyAndHash(new FileInputStream(new File(f,"Sample_Route.oilroute")), new File(tmp,"copy.zip"));
            String b = ArchiveProbe.copyAndHash(new FileInputStream(new File(f,"Sample_Route.zip")), new File(tmp,"copy2.zip"));
            if(!a.equals(b)) throw new AssertionError("Hash mismatch");
            for(String name: new String[]{"Sample_Route.oilroute","Sample_Database.oildb","Sample_Route.zip"}) {
                File dest = new File(tmp, name); dest.mkdir();
                if(!ArchiveProbe.extract(new File(f,name),dest).startsWith("2 files")) throw new AssertionError(name);
            }
            for(String name: new String[]{"unsafe.zip","not_zip.zip"}) {
                File dest=new File(tmp,name); dest.mkdir();
                try { ArchiveProbe.extract(new File(f,name),dest); throw new AssertionError("Accepted "+name); }
                catch(IOException expected) {}
            }
            if(new File(tmp,"escape.txt").exists()) throw new AssertionError("Path escape");
            System.out.println("PASS: ZIP extraction, duplicate hash, invalid ZIP and traversal rejection");
        } finally { ArchiveProbe.deleteTree(tmp); }
    }
}
