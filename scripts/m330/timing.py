"""Add monotonic timestamps only to the private acceptance build."""
import subprocess
from pathlib import Path


def build(work, prefix="D330"):
    if prefix not in ("D330","D331"):
        raise ValueError("unexpected schedule")
    subprocess.run(["sh", "scripts/m514/build.sh", work], check=True)
    model = work / "DeepSeekChatModel.java"
    buf = work / "BoundedReply.java"
    buf.write_bytes((work / "src/main/java/com/psar/ai/service/chat" / buf.name).read_bytes())

    def patch(path, needle, replacement):
        source = path.read_text()
        if source.count(needle) != 1:
            raise ValueError("timing instrumentation source changed")
        path.write_text(source.replace(needle, replacement))

    patch(model, 'if (turnKey.startsWith("D329-")', '''if (limit != switch(turnKey){
                  case "D330-04","D330-05","D330-06","D330-07","D330-15","D330-16" -> 200;
                  case "D330-08","D330-09","D330-10","D330-11","D330-12","D330-13","D330-14" -> 500;
                  default -> -1;
              }) throw invalid();
              if (turnKey.startsWith("D329-")'''.replace('D330-', prefix+'-'))
    patch(model, 'return transport.apply(request)', '''reader.startNs = System.nanoTime();
            return transport.apply(request)''')
    patch(model, 'ChatResponse read(String data)', '''private long startNs;
        ChatResponse read(String data)''')
    patch(model, 'hasText |= !text.isBlank();', '''if (!hasText && !text.isBlank()) {
                long now = System.nanoTime();
                write("firstContentNs",now);
                write("requestNs",startNs);
            }
            hasText |= !text.isBlank();''')
    patch(buf, 'private int sent;', '''private int sent;
    private long entered;
    private boolean released;
    private void release(String value) {
        if (!released && !value.isBlank()) {
            released = true;
            long now = System.nanoTime();
            com.psar.acceptance.Trace.write("bufferStartNs",entered);
            com.psar.acceptance.Trace.write("releaseNs",now);
        }
        emit.accept(value);
    }''')
    patch(buf, 'received.append(chunk);', '''if (entered == 0 && !chunk.isBlank()) entered = System.nanoTime();
        received.append(chunk);''')
    patch(buf, 'emit.accept(received.substring(sent, end))', 'release(received.substring(sent, end))')
    patch(buf, 'emit.accept(received.substring(sent))', 'release(received.substring(sent))')
    classes = work / "classes"
    subprocess.run(["javac", "-proc:full", "-cp", str(classes)+":"+(work/"cp").read_text(),
                    "-d", classes, model, buf], check=True)


def stages(row):
    trace = row["trace"]
    def stamp(key):
        value, = [e[key] for e in trace if key in e]
        return value
    start, content, entry, release = map(stamp, ("requestNs","firstContentNs","bufferStartNs","releaseNs"))
    if not start < content <= entry <= release:
        raise ValueError("invalid stage order")
    return dict(first_content_ms=(content-start)/1e6, handoff_ms=(entry-content)/1e6,
                buffer_ms=(release-entry)/1e6)
