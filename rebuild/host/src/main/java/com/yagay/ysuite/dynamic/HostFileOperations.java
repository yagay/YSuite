package com.yagay.ysuite.dynamic;

import android.os.Environment;
import java.io.*;
import java.nio.file.*;
import org.json.JSONObject;

/** Shared-storage operations only, staged tree/archive writes; no overwrite or recursive deletion. */
final class HostFileOperations {
    private HostFileOperations(){}
    static HostOperations.Result run(String action,String input)throws Exception{
        if(!Environment.isExternalStorageManager())return result("DENIED");
        File root=Environment.getExternalStorageDirectory().getCanonicalFile();
        JSONObject args=new JSONObject(input);
        Path source=resolve(root,args.getString("source"));
        if(source.equals(root.toPath()))return result("DENIED");
        if(action.equals("mkdir")){
            Files.createDirectory(source);return result("COMPLETED");
        }
        if(!Files.exists(source,LinkOption.NOFOLLOW_LINKS))return result("NOT_FOUND");
        if(action.equals("delete_file")){
            // Empty directory or single file; never recursive.
            Files.delete(source);return result("COMPLETED");
        }
        Path destination=resolve(root,args.getString("destination"));
        if(destination.equals(root.toPath())||destination.equals(source)||destination.startsWith(source))return result("INVALID_DESTINATION");
        if(Files.exists(destination,LinkOption.NOFOLLOW_LINKS))return result("CONFLICT");
        if(action.equals("move_file")){
            Files.move(source,destination);return result("COMPLETED");
        }
        if(action.equals("copy_tree")||action.equals("zip_create")||action.equals("zip_extract")){
            return HostArchiveOperations.run(action,source,destination);
        }
        if(action.equals("copy_file")){
            if(!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS))return result("FILE_ONLY");
            // Stage adjacent to final path; do not leave a partial visible destination.
            Path temp=Files.createTempFile(destination.getParent(),".ysuite-copy-",".tmp");
            try{
                Files.copy(source,temp,StandardCopyOption.REPLACE_EXISTING);
                Files.move(temp,destination);
                return result("COMPLETED");
            }finally{Files.deleteIfExists(temp);}
        }
        return result("UNSUPPORTED");
    }
    static Path resolve(File root,String relative)throws IOException{
        if(relative.isBlank()||relative.startsWith("/")||relative.contains("\\")||relative.length()>2048)throw new IOException("invalid relative path");
        Path base=root.toPath(),path=base;
        for(String part:relative.split("/",-1)){
            if(part.isBlank()||part.equals(".")||part.equals("..")||part.indexOf(0)>=0)throw new IOException("invalid path segment");
            path=path.resolve(part);
            if(Files.isSymbolicLink(path))throw new IOException("symlink denied");
        }
        Path canonical=path.toFile().getCanonicalFile().toPath();
        if(!canonical.startsWith(base))throw new IOException("outside storage");
        return canonical;
    }
    private static HostOperations.Result result(String status){return new HostOperations.Result(status,"");}
}
