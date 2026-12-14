"""Genera docs/app/guia.json con la guía de biomecánica de la app (Biomechanics.kt).
Se ejecuta al publicar la web, así la guía web siempre coincide con la de la app."""
import json, re, sys, os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, 'app/src/main/java/com/padelgrabber/training/Biomechanics.kt')
OUT = os.path.join(ROOT, 'docs/app/guia.json')

src = open(SRC, encoding='utf-8').read()
TOK = re.compile(r'"(?:[^"\\]|\\.)*"|-?\d+(?:\.\d+)?f?|[A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z_][A-Za-z0-9_]*)*|[(),]')

def tokens(text):
    out = []
    for t in TOK.findall(text):
        out.append(t)
    return out

class P:
    def __init__(self, toks): self.t = toks; self.i = 0
    def peek(self): return self.t[self.i] if self.i < len(self.t) else None
    def next(self): v = self.t[self.i]; self.i += 1; return v
    def expr(self):
        a = self.atom()
        if self.peek() == 'to':
            self.next(); b = self.atom(); return (a, b)
        return a
    def atom(self):
        t = self.next()
        if t.startswith('"'): return json.loads(t)
        if re.match(r'-?\d', t): return float(t.rstrip('f'))
        if t == 'null': return None
        if self.peek() == '(':
            self.next(); args = []
            while self.peek() != ')':
                args.append(self.expr())
                if self.peek() == ',': self.next()
            self.next()
            return {'call': t, 'args': args}
        return t

# --- métricas
metrics = {m.group(1): {'label': m.group(2), 'unit': m.group(3)}
           for m in re.finditer(r'^\s+([A-Z]+)\("([^"]+)", "([^"]*)", [\d.]+f\)', src, re.M)}

def rng(r, unit):
    lo, hi = r['args']
    f = lambda v: str(int(v)) if abs(v - int(v)) < 0.01 else ('%.1f' % v).replace('.', ',')
    if lo is not None and hi is not None: return f(lo) + '–' + f(hi) + unit
    if lo is not None: return '≥ ' + f(lo) + unit
    if hi is not None: return '≤ ' + f(hi) + unit
    return '—'

def sections(call):
    return [{'title': s['args'][0], 'items': s['args'][1]['args']} for s in call['args']]

# --- golpes
a = src.index('enum class Stroke('); a = src.index('{', src.index(') {', a)) + 1
b = src.index('companion object', a)
body = src[a:b]
strokes = []
for m in re.finditer(r'^    ([A-Z]+)\(', body, re.M):
    p = P(tokens(body[m.end() - 1:])); p.next()
    args = []
    while p.peek() != ')':
        args.append(p.expr())
        if p.peek() == ',': p.next()
    title, summary, ranges, secs, camera = args
    strokes.append({'id': m.group(1), 'title': title, 'summary': summary, 'camera': camera,
                    'metrics': [{'label': metrics[k.split('.')[1]]['label'], 'range': rng(v, metrics[k.split('.')[1]]['unit'])} for k, v in ranges['args']],
                    'sections': sections(secs)})

# --- temas generales
g = src.index('object GeneralGuide'); g = src.index('listOf(', g)
p = P(tokens(src[g:])); topics_call = p.atom()
topics = [{'title': t[0], 'sections': sections(t[1])} for t in topics_call['args']]

json.dump({'strokes': strokes, 'topics': topics}, open(OUT, 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
print('guia.json:', len(strokes), 'golpes,', len(topics), 'temas')
