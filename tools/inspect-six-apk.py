"""Read actual binary manifest attributes (UTF8 or UTF16 string pools)."""
import json
import struct
import sys
import zipfile
with zipfile.ZipFile(sys.argv[1]) as z:
    data=z.read('AndroidManifest.xml')
strings=[]
result={}
offset=8
while offset<len(data):
    kind,header,size=struct.unpack_from('<HHI',data,offset)
    if kind==1:
        count,_,flags,start,_=struct.unpack_from('<IIIII',data,offset+8)
        def length(pos,utf8):
            if utf8:
                n=data[pos];pos+=1
                if n&128:n=((n&127)<<8)|data[pos];pos+=1
            else:
                n=struct.unpack_from('<H',data,pos)[0];pos+=2
                if n&32768:n=((n&32767)<<16)|struct.unpack_from('<H',data,pos)[0];pos+=2
            return n,pos
        for i in range(count):
            p=offset+start+struct.unpack_from('<I',data,offset+header+4*i)[0]
            if flags&256:
                _,p=length(p,True);n,p=length(p,True);s=data[p:p+n].decode('utf8')
            else:
                n,p=length(p,False);s=data[p:p+2*n].decode('utf-16le')
            strings.append(s)
    elif kind==0x102:
        name=struct.unpack_from('<I',data,offset+20)[0]
        attrStart,attrSize,count=struct.unpack_from('<HHH',data,offset+24)
        if strings[name]=='manifest':
            for i in range(count):
                p=offset+16+attrStart+i*attrSize
                _,n,raw=struct.unpack_from('<III',data,p)
                typ=data[p+15];value=struct.unpack_from('<I',data,p+16)[0]
                result[strings[n]]=strings[raw] if raw!=0xffffffff else strings[value] if typ==3 else value
    offset+=size
assert result.get('package')=='com.byron.stemlab.six',result
assert result.get('versionCode')==5,result
assert result.get('versionName')=='0.5.0-six-preview',result
print(json.dumps(result,indent=2))
