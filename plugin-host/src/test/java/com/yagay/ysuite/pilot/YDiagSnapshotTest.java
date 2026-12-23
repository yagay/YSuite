package com.yagay.ysuite.pilot;
import java.io.*;
import java.nio.charset.StandardCharsets;
public final class YDiagSnapshotTest {
  static YDiagSnapshot.Counts read(String rows) throws IOException {
    return YDiagSnapshot.read(new ByteArrayInputStream(rows.getBytes(StandardCharsets.US_ASCII)),"com.example.app",10100);
  }
  public static void main(String[] args) throws Exception {
    var c=read("PID UID NAME\n1 root init\n34 10100 com.example.app\n35 10100 com.example.app:suffix\n36 10100 com.example.appx\n34 10100 com.example.app\n37 0 com.example.app:wrongUid\n");
    if(!c.mainRunning()||c.processes()!=2)throw new AssertionError(c);
    if(read("PID UID NAME\n").processes()!=0)throw new AssertionError();
    if(read("PID UID NAME\n1 10100 com.example.app:remote\n").mainRunning())throw new AssertionError();
    if(read("PID UID NAME\n44 110100 com.example.app\n").processes()!=0)throw new AssertionError("cross-user UID");
    for(String bad:new String[]{"no header","PID UID NAME\n"+"x".repeat(600),"PID UID NAME\n"+"1 10100 system\n".repeat(65_536)}) {
      try{read(bad);throw new AssertionError("accepted invalid output");}catch(IOException expected){}
    }
  }
}
