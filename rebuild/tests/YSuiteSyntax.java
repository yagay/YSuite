import java.util.*;
import javax.tools.*;
import com.sun.source.util.JavacTask;
public class YSuiteSyntax {
 public static void main(String[] args)throws Exception {
   var compiler=ToolProvider.getSystemJavaCompiler(); if(compiler==null)throw new RuntimeException("JDK compiler unavailable");
   var diagnostics=new DiagnosticCollector<JavaFileObject>();
   try(var manager=compiler.getStandardFileManager(diagnostics,null,java.nio.charset.StandardCharsets.UTF_8)){
     var task=(JavacTask)compiler.getTask(null,manager,diagnostics,List.of("-proc:none","-source","17"),null,manager.getJavaFileObjectsFromStrings(Arrays.asList(args)));
     int count=0;for(var ignored:task.parse())count++;
     boolean error=false;for(var d:diagnostics.getDiagnostics())if(d.getKind()==Diagnostic.Kind.ERROR){System.err.println(d);error=true;}
     System.out.println("Parsed "+count+" Java source files (syntax only)");if(error)System.exit(1);
   }
 }
}
