import com.sun.source.util.JavacTask;
import javax.tools.*;
import java.util.*;
public class ParseJava {
    public static void main(String[] args) throws Exception {
        var c=ToolProvider.getSystemJavaCompiler();
        var d=new DiagnosticCollector<JavaFileObject>();
        try(var fm=c.getStandardFileManager(d,null,java.nio.charset.StandardCharsets.UTF_8)) {
            var t=(JavacTask)c.getTask(null,fm,d,List.of("-proc:none","--release","17"),null,fm.getJavaFileObjectsFromStrings(Arrays.asList(args)));
            for(var unit:t.parse())System.out.println("Parsed: "+unit.getSourceFile().getName());
            for(var err:d.getDiagnostics())if(err.getKind()==Diagnostic.Kind.ERROR){System.err.println(err);System.exit(1);}
        }
    }
}
