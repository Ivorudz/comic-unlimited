import re,sys
t=open('ComicUnlimited/CommunitySetup.swift').read(); o=sys.argv[1]
d={}
for m in re.finditer(r'static let (\w+) = """\n(.*?)\n    """( \+ [\w +]+)?',t,re.S):
    d[m[1]]=('\n'.join(l[4:] if l.startswith('    ') else l for l in m[2].split('\n')),m[3] or '')
def full(n): b,s=d[n]; return b+'\n'+'\n'.join(d[x.strip()][0] for x in s.split('+') if x.strip())
open(o+'/full.sql','w').write(full('sql')); open(o+'/upd.sql','w').write(full('updateV3'))
k=open('android/app/src/main/java/com/comicunlimited/app/Community.kt').read()
kb={m[1]:m[2] for m in re.finditer(r'val (V\d_BODY) get\(\) = """\n(.*?)\n?"""',k,re.S)}
print('v6 igual en los dos:',kb['V6_BODY'].strip()==d['v6'][0].strip())
