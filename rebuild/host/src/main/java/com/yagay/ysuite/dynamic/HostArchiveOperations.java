package com.yagay.ysuite.dynamic;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.zip.*;
/** Bounded staged directory copies and ZIP operations with strict path and link validation. */
final class HostArchiveOperations {
    private static final long MAX_BYTES=20L*1024*1024*1024;
    private static final int MAX_ENTRIES=50000;
    private static final class Budget {
        long bytes;int entries;
        void entry()throws IOException{if(++entries>MAX_ENTRIES)throw new IOException("entry limit");}
        void bytes(int n)throws IOException{bytes+=n;if(bytes>MAX_BYTES)throw new IOException("byte limit");}
    }
    static HostOperations.Result run(String op,Path source,Path destination)throws Exception{
        boolean directory=op.equals("copy_tree")||op.equals("zip_extract");
        if(op.equals("copy_tree")&&!Files.isDirectory(source,LinkOption.NOFOLLOW_LINKS))return new HostOperations.Result("DIRECTORY_REQUIRED","");
        Path stage=directory?Files.createTempDirectory(destination.getParent(),".ysuite-tree-"):Files.createTempFile(destination.getParent(),".ysuite-zip-",".tmp");
        try{
            Budget budget=new Budget();
            switch(op){
                case "copy_tree" -> copyTree(source,stage,budget);
                case "zip_create" -> zip(source,stage,budget);
                case "zip_extract" -> unzip(source,stage,budget);
                default -> throw new IOException("operation");
            }
            Files.move(stage,destination);return new HostOperations.Result("COMPLETED",budget.entries+" entries");
        }finally{if(Files.exists(stage,LinkOption.NOFOLLOW_LINKS))cleanup(stage);}
    }
    private static void copyTree(Path source,Path stage,Budget budget)throws IOException{
        Files.walkFileTree(source,new SimpleFileVisitor<>(){
            @Override public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes attr)throws IOException{
                budget.entry();if(Files.isSymbolicLink(dir))throw new IOException("symlink");
                Path relative=source.relativize(dir);if(!relative.toString().isEmpty())Files.createDirectory(stage.resolve(relative));return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file,BasicFileAttributes attr)throws IOException{
                budget.entry();if(!attr.isRegularFile()||Files.isSymbolicLink(file))throw new IOException("unsupported entry");
                try(InputStream in=Files.newInputStream(file);OutputStream out=Files.newOutputStream(stage.resolve(source.relativize(file)),StandardOpenOption.CREATE_NEW)){copy(in,out,budget);}
                return FileVisitResult.CONTINUE;
            }
        });
    }
    private static void zip(Path source,Path stage,Budget budget)throws IOException{
        try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(stage))){
            if(Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS)){
                budget.entry();zip.putNextEntry(new ZipEntry(source.getFileName().toString()));
                try(InputStream in=Files.newInputStream(source)){copy(in,zip,budget);}zip.closeEntry();return;
            }
            if(!Files.isDirectory(source,LinkOption.NOFOLLOW_LINKS))throw new IOException("unsupported source");
            Files.walkFileTree(source,new SimpleFileVisitor<>(){
                @Override public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes attr)throws IOException{
                    budget.entry();if(Files.isSymbolicLink(dir))throw new IOException("symlink");
                    String name=source.relativize(dir).toString();if(!name.isEmpty()){zip.putNextEntry(new ZipEntry(name+"/"));zip.closeEntry();}
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFile(Path file,BasicFileAttributes attr)throws IOException{
                    budget.entry();if(!attr.isRegularFile()||Files.isSymbolicLink(file))throw new IOException("unsupported entry");
                    zip.putNextEntry(new ZipEntry(source.relativize(file).toString()));try(InputStream in=Files.newInputStream(file)){copy(in,zip,budget);}zip.closeEntry();
                    return FileVisitResult.CONTINUE;
                }
            });
        }
    }
    private static void unzip(Path source,Path stage,Budget budget)throws IOException{
        Set<Path> seen=new HashSet<>();
        try(ZipInputStream zip=new ZipInputStream(Files.newInputStream(source))){
            ZipEntry entry;while((entry=zip.getNextEntry())!=null){
                budget.entry();String name=entry.getName();if(name.isBlank()||name.startsWith("/")||name.contains("\\")||name.indexOf(0)>=0)throw new IOException("unsafe entry");
                Path relative=Path.of(name);for(Path part:relative)if(part.toString().equals("..")||part.toString().equals("."))throw new IOException("unsafe entry");
                Path output=stage.resolve(relative).normalize();
                if(output.equals(stage)||!output.startsWith(stage)||!seen.add(output))throw new IOException("unsafe duplicate entry");
                if(entry.isDirectory())Files.createDirectories(output);
                else{Files.createDirectories(output.getParent());try(OutputStream out=Files.newOutputStream(output,StandardOpenOption.CREATE_NEW)){copy(zip,out,budget);}}
                zip.closeEntry();
            }
        }
    }
    private static void copy(InputStream in,OutputStream out,Budget budget)throws IOException{
        byte[] buffer=new byte[65536];int n;while((n=in.read(buffer))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();budget.bytes(n);out.write(buffer,0,n);}
    }
    /** Deletes only the temporary staging path created by this operation. */
    private static void cleanup(Path stage)throws IOException{
        Files.walkFileTree(stage,new SimpleFileVisitor<>(){
            @Override public FileVisitResult visitFile(Path file,BasicFileAttributes attr)throws IOException{Files.deleteIfExists(file);return FileVisitResult.CONTINUE;}
            @Override public FileVisitResult postVisitDirectory(Path dir,IOException failure)throws IOException{if(failure!=null)throw failure;Files.deleteIfExists(dir);return FileVisitResult.CONTINUE;}
        });
    }
}
