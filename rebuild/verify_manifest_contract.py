"""Read the merged binary AndroidManifest.xml from actual APKs, not source manifests."""
import zipfile,struct
U16=lambda b,o:struct.unpack_from('<H',b,o)[0]
U32=lambda b,o:struct.unpack_from('<I',b,o)[0]
def parse(b):
    p=8; strings=[]; stack=[]; out=[]
    while p<len(b):
        t,hs,size=struct.unpack_from('<HHI',b,p)
        if size<8: raise ValueError((p,t,size))
        if t==1:
            cnt,sty,flags,start,st=struct.unpack_from('<IIIII',b,p+8)
            def u8(q):
                v=b[q];return ((v&127)<<8|b[q+1],q+2) if v&128 else (v,q+1)
            for i in range(cnt):
                q=p+start+U32(b,p+hs+4*i)
                if flags&256:
                    _,q=u8(q);n,q=u8(q);s=b[q:q+n].decode('utf-8','replace')
                else:
                    n=U16(b,q);q+=2
                    if n&32768:n=((n&32767)<<16)|U16(b,q);q+=2
                    s=b[q:q+n*2].decode('utf-16le','replace')
                strings.append(s)
        elif t==0x102:
            def s(i):return strings[i] if i!=0xffffffff and i<len(strings) else None
            name=s(U32(b,p+20)); astart,asize,acount=struct.unpack_from('<HHH',b,p+24)
            attrs={}
            for i in range(acount):
                q=p+16+astart+i*asize
                ns,key,raw=struct.unpack_from('<III',b,q)
                typ=b[q+15];v=U32(b,q+16)
                value=s(raw) if raw!=0xffffffff else (s(v) if typ==3 else (bool(v) if typ==18 else v))
                attrs[s(key)]=value
            out.append((tuple(stack),name,attrs));stack.append(name)
        elif t==0x103:stack.pop()
        p+=size
    return out

def check_manifest(nodes, spec):
    pkg=spec['package']
    manifest=next(a for _,tag,a in nodes if tag=='manifest')
    assert manifest.get('package')==pkg, "Manifest package mismatch"
    elements=lambda tag: [a for stack,t,a in nodes if t==tag and stack==('manifest',)]
    components=lambda tag: [a for stack,t,a in nodes if t==tag and stack==('manifest','application')]
    local=pkg+'.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'
    declared=elements('permission')
    assert len(declared)<=1 and all(a.get('name')==local and a.get('protectionLevel')==2 for a in declared), "Unexpected declared permission"
    assert all(declared and a.get('name')==local for tag in ('uses-permission','uses-permission-sdk-23') for a in elements(tag)), "Plugin requests device permissions"
    assert not components('activity') and not components('activity-alias'), "Plugin owns launcher/activity"
    receivers=components('receiver')
    assert len(receivers)<=1 and all(a.get('name')=='androidx.profileinstaller.ProfileInstallReceiver' and a.get('exported') is True and a.get('permission')=='android.permission.DUMP' for a in receivers), "Unexpected receiver"
    assert all(a.get('exported') is not True for a in components('provider')), "Exported provider"
    services=[a for a in components('service') if not (a.get('name')=='androidx.room.MultiInstanceInvalidationService' and a.get('exported') is False and not a.get('permission'))]
    assert len(services)==1 and services[0].get('exported') is True and services[0].get('permission')=='com.yagay.ysuite.plugin.HOST', "Incompatible plugin service"
    # Identify service children by sequential tree positions, not metadata from a different service.
    metadata={};actions=[];selected=False
    for stack,tag,a in nodes:
        if stack==('manifest','application') and tag=='service':
            selected=a==services[0]
        elif selected and stack==('manifest','application','service') and tag=='meta-data':
            metadata[a.get('name')]=a.get('value')
        elif selected and stack==('manifest','application','service','intent-filter') and tag=='action':
            actions.append(a.get('name'))
    assert 'com.yagay.ysuite.plugin.BIND' in actions, "Plugin discovery action missing"
    assert metadata.get('ysuite.plugin.id')==spec['id'] and metadata.get('ysuite.plugin.api')==1 and metadata.get('ysuite.plugin.common')==spec['common'], "SDK metadata mismatch"
    assert set(filter(None,metadata.get('ysuite.plugin.capabilities','').split(',')))==set(spec['capabilities']), "Capability metadata mismatch"

def verify_plugin(apk, spec):
    with zipfile.ZipFile(apk) as z:
        check_manifest(parse(z.read('AndroidManifest.xml')),spec)
        assert all(not n.startswith('META-INF/xposed/') and n!='assets/xposed_init' for n in z.namelist()), "Independent Xposed registration"
        assert all(not n.startswith('lib/') or not n.endswith('.so') or n.startswith('lib/arm64-v8a/') for n in z.namelist()), "Unsupported ABI"
