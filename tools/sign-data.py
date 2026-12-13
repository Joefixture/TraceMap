"""Sign a checked pair of official DB-IP CSV gzip files. Never distribute the private key."""
import sys,hashlib,base64,json,subprocess,re,pathlib
month,city,asn,key=sys.argv[1:]
assert re.fullmatch(r'20\d\d-(0[1-9]|1[0-2])',month)
def entry(kind,path):
 f=pathlib.Path(path)
 return dict(url=f'https://download.db-ip.com/free/dbip-{kind}-lite-{month}.csv.gz',size=f.stat().st_size,sha256=hashlib.sha256(f.read_bytes()).hexdigest())
body=json.dumps(dict(month=month,city=entry('city',city),asn=entry('asn',asn)),separators=(',',':')).encode()
sig=subprocess.run(['openssl','dgst','-sha256','-sign',key],input=body,stdout=subprocess.PIPE,check=True).stdout
print(json.dumps(dict(payload=base64.b64encode(body).decode(),signature=base64.b64encode(sig).decode())))
