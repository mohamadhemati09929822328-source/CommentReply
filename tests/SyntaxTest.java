import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.tools.*;
import com.sun.source.util.JavacTask;
public class SyntaxTest {
 public static void main(String[] args) throws Exception {
  JavaCompiler compiler=ToolProvider.getSystemJavaCompiler();DiagnosticCollector<JavaFileObject> diagnostics=new DiagnosticCollector<>();
  try(StandardJavaFileManager files=compiler.getStandardFileManager(diagnostics,null,java.nio.charset.StandardCharsets.UTF_8);var paths=Files.walk(Path.of(args[0]))) {
   List<File> sources=paths.filter(p->p.toString().endsWith(".java")).map(Path::toFile).toList();
   JavacTask task=(JavacTask)compiler.getTask(null,files,diagnostics,List.of("--release","17","-proc:none"),null,files.getJavaFileObjectsFromFiles(sources));
   task.parse();for(var d:diagnostics.getDiagnostics())if(d.getKind()==Diagnostic.Kind.ERROR)throw new AssertionError(d.toString());
   System.out.println("PASS: Java syntax parsed for "+sources.size()+" source files (not Android compilation)");
  }
 }
}
