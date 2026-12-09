"""Windows process identity and exclusive workspace ownership."""
from pathlib import Path
import ctypes as C,ctypes.wintypes as W,json,os,time,datetime,hashlib
MODULE=Path(__file__).resolve().parents[2]/"experiments/matching-engine"
K=C.WinDLL('kernel32',use_last_error=True)
def bind(name,result,args):
 f=getattr(K,name);f.restype=result;f.argtypes=args;return f
close=bind('CloseHandle',W.BOOL,[W.HANDLE]);wait=bind('WaitForSingleObject',W.DWORD,[W.HANDLE,W.DWORD]);openprocess=bind('OpenProcess',W.HANDLE,[W.DWORD,W.BOOL,W.DWORD]);times=bind('GetProcessTimes',W.BOOL,[W.HANDLE,*[C.POINTER(W.FILETIME)]*4]);injob=bind('IsProcessInJob',W.BOOL,[W.HANDLE,W.HANDLE,C.POINTER(W.BOOL)]);mutex=bind('CreateMutexW',W.HANDLE,[C.c_void_p,W.BOOL,W.LPCWSTR]);release=bind('ReleaseMutex',W.BOOL,[W.HANDLE])
def utc():return datetime.datetime.now(datetime.timezone.utc).isoformat()
def write(path,value):
 path=Path(path);tmp=path.with_name(path.name+'.tmp');tmp.write_text(json.dumps(value,indent=2,ensure_ascii=True),encoding='utf-8');os.replace(tmp,path)
def sha(path):
 h=hashlib.sha256()
 with Path(path).open('rb') as f:
  for chunk in iter(lambda:f.read(1024*1024),b''):h.update(chunk)
 return h.hexdigest()
def own_info(pid=None):
 pid=pid or os.getpid();h=openprocess(0x1000|0x100000,False,pid)
 if not h:return None
 try:
  fs=[W.FILETIME() for _ in range(4)]
  if not times(h,*[C.byref(x) for x in fs]):return None
  size=W.DWORD(32768);buf=C.create_unicode_buffer(size.value);f=bind('QueryFullProcessImageNameW',W.BOOL,[W.HANDLE,W.DWORD,W.LPWSTR,C.POINTER(W.DWORD)]);ok=f(h,0,buf,C.byref(size));flag=W.BOOL();injob(h,None,C.byref(flag))
  return {'pid':pid,'creationFileTime':(fs[0].dwHighDateTime<<32)|fs[0].dwLowDateTime,'image':buf.value if ok else None,'insideAnyJob':bool(flag.value),'alive':wait(h,0)==258}
 finally:close(h)
def same_process(record):
 now=own_info(record['pid']);return bool(now and now['alive'] and now['creationFileTime']==record['creationFileTime'] and now['image']==record['image'])
class Lease:
 def __init__(self,suffix='coordinator'):
  name='Local\\AlphaMatcher.Stage5A.'+hashlib.sha256(str(MODULE).casefold().encode()).hexdigest()[:20]+'.'+suffix
  self.h=mutex(None,False,name)
  if not self.h:raise OSError(C.get_last_error(),'Create owned mutex')
  status=wait(self.h,0)
  if status not in [0,128]:close(self.h);self.h=None;raise RuntimeError('ALREADY_RUNNING: workspace '+suffix+' mutex is owned')
 def close(self):
  if self.h:release(self.h);close(self.h);self.h=None
