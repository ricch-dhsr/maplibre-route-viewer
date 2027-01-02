import json, zipfile, sqlite3, io, pathlib, struct, zlib
root=pathlib.Path(__file__).resolve().parents[1]
out=root/'fixtures'; out.mkdir(exist_ok=True)
def png():
    w,h=16,16
    def chunk(t,d): return struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d)&0xffffffff)
    return b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>2I5B',w,h,8,2,0,0,0))+chunk(b'IDAT',zlib.compress((b'\x00'+b'\xf0\xf0\xf0'*w)*h))+chunk(b'IEND',b'')
route=out/'Sample_Route.oilroute'
with zipfile.ZipFile(route,'w',zipfile.ZIP_DEFLATED) as z:
    z.writestr('manifest.json',json.dumps({'format':'import-probe-route','test_only':True,'stops':[{'id':'test-1','address':'SYNTHETIC TEST STOP — NOT FOR DELIVERY','latitude':0,'longitude':0,'ticket':'tickets/001.png'}]}))
    z.writestr('tickets/001.png',png())
(out/'Sample_Route.zip').write_bytes(route.read_bytes())
db=out/'sample.sqlite'
if db.exists(): db.unlink()
with sqlite3.connect(db) as c:
    c.execute('create table sample (id integer primary key, note text)')
    c.execute("insert into sample(note) values ('Synthetic database for attachment testing only')")
with zipfile.ZipFile(out/'Sample_Database.oildb','w',zipfile.ZIP_DEFLATED) as z:
    z.writestr('manifest.json',json.dumps({'format':'import-probe-db','test_only':True,'database':'sample.sqlite'}))
    z.write(db,'sample.sqlite')
db.unlink()
with zipfile.ZipFile(out/'unsafe.zip','w') as z: z.writestr('../escape.txt','reject')
(out/'not_zip.zip').write_text('not a zip')
