"""Makes desktop/src/main/resources/separate.onnx: how Demucs' htdemucs_6s is computed, with none of its numbers. They are read where they
lie in Meta's own file (a zip that is not compressed), so the program carries only the way and the person fetches the model.

Needs demucs 4.1, torch 2.16, onnx and onnxruntime, and Meta's 5c90dfd2-34c22ccb.th in ./model. Run it there; it writes model/separate.onnx."""
import torch,zipfile,struct,numpy as np,onnx,time,os,sys
from onnx import TensorProto,helper,numpy_helper
from pathlib import Path
from demucs.pretrained import get_model
TH='5c90dfd2-34c22ccb.th'; N=343980
class Core(torch.nn.Module):
    def __init__(s,m): super().__init__(); s.m=m
    def forward(s,mag,mix,which):
        m=s.m; m._spec=lambda x:None; m._magnitude=lambda z:mag
        m._mask=lambda z,x:x
        got={}
        def ispec(z,length=None,scale=0): got['z']=z; return torch.zeros((),dtype=mix.dtype)
        m._ispec=ispec; xt=m(mix); return got['z'].index_select(1,which)[:,0],xt.index_select(1,which)[:,0]
class P: 
    def __init__(s,t): s.t=t
    def to(s,d): return s.t
def main():
    os.makedirs("onnx",exist_ok=True); m=get_model("5c90dfd2",repo=Path("model").resolve()); m=m.models[0] if hasattr(m,'models') else m; m.eval()
    spec=m._spec; mix=torch.randn(1,2,N)*.1; z=spec(mix); mag=m._magnitude(z); print('mag',tuple(mag.shape))
    c=Core(m).eval(); W=torch.tensor([4])
    with torch.no_grad(): want=c(mag,mix,W); print([tuple(w.shape) for w in want])
    torch.onnx.export(c,(mag,mix,W),'onnx/raw.onnx',dynamo=True,opset_version=18,input_names=['spectrum','wave','source'],output_names=['its_spectrum','its_wave'],optimize=True,external_data=False)
    g=onnx.load('onnx/raw.onnx'); print('raw MB',os.path.getsize('onnx/raw.onnx')/1e6,'nodes',len(g.graph.node))
    # where each tensor lies in the file
    pk=torch.load('model/'+TH,map_location='cpu',weights_only=False); state=pk['state']; zf=zipfile.ZipFile('model/'+TH); raw=open('model/'+TH,'rb').read(); where={}
    for i in zf.infolist():
        if '/data/' in i.filename:
            a,b=struct.unpack('<HH',raw[i.header_offset+26:i.header_offset+30]); o=i.header_offset+30+a+b; where[raw[o:o+i.file_size]]=(o,i.file_size)
    by={}
    for k,v in state.items():
        b=v.contiguous().numpy().tobytes()
        if b in where: by.setdefault((tuple(v.shape),v.float().numpy().tobytes()),(k,*where[b]))
        else: print('not whole in the file',k,v.shape)
    # the same numbers in another shape (a scale given one more axis) lie in the file just the same
    flat={k[1]:v for k,v in by.items()}
    keep=[];casts=[];n=0;left=0
    for t in g.graph.initializer:
        a=numpy_helper.to_array(t); hit=by.get((a.shape,a.tobytes())) if a.dtype==np.float32 else None; tr=False
        if hit is None and a.dtype==np.float32 and a.ndim==2: hit=by.get((a.T.shape,a.T.tobytes())); tr=hit is not None
        if hit is None and a.dtype==np.float32: hit=flat.get(a.tobytes())
        if hit is None or a.size<8: keep.append(t); left+=a.nbytes; (a.dtype==np.float32 and a.size>=8 and print('left inside',t.name,a.shape,'%d different numbers'%len(np.unique(a)),a.ravel()[:4])); continue
        k,o,size=hit; e=TensorProto(name=t.name+'_half',data_type=TensorProto.FLOAT16,dims=a.T.shape if tr else a.shape,data_location=TensorProto.EXTERNAL)
        for q,v in(('location',TH),('offset',str(o)),('length',str(size))): x=e.external_data.add(); x.key=q; x.value=v
        keep.append(e); mid=t.name+'_t' if tr else t.name; casts.append(helper.make_node('Cast',[e.name],[mid],to=TensorProto.FLOAT)); n+=1
        if tr: casts.append(helper.make_node('Transpose',[mid],[t.name],perm=[1,0]))
    nodes=casts+list(g.graph.node); del g.graph.node[:]; g.graph.node.extend(nodes); del g.graph.initializer[:]; g.graph.initializer.extend(keep); del g.graph.value_info[:]
    for x in g.graph.node: del x.metadata_props[:]; x.doc_string=''
    del g.metadata_props[:]; del g.graph.metadata_props[:]
    onnx.save(g,'model/separate.onnx'); print('weights pointed at',n,'inside KB',left//1024,'graph KB',os.path.getsize('model/separate.onnx')//1024,'ir',g.ir_version,[(o.domain,o.version) for o in g.opset_import])
    import onnxruntime as ort
    o=ort.SessionOptions(); o.intra_op_num_threads=4; t=time.time(); s=ort.InferenceSession('model/separate.onnx',o,providers=['CPUExecutionProvider']); print('open %.1fs'%(time.time()-t)); t=time.time()
    got=s.run(None,{'spectrum':mag.numpy(),'wave':mix.numpy(),'source':W.numpy()}); print('run %.1fs'%(time.time()-t))
    for a,b in zip(got,want): b=b.numpy(); print('largest difference %.2e of a largest %.2e'%(np.abs(a-b).max(),np.abs(b).max()))
main()
