'use strict';
(() => {
 const canvas=document.getElementById('signature-canvas'), form=document.getElementById('signature-form');
 if(!canvas||!form)return;
 const ctx=canvas.getContext('2d'); let drawing=false, ink=false, ready=false;
 const clear=()=>{ctx.fillStyle='#ffffff';ctx.fillRect(0,0,600,200);ctx.strokeStyle='#111111';ctx.lineWidth=2;ctx.lineCap='round';ink=false;ready=false;document.getElementById('signature-file').value='';};
 clear();
 const point=e=>{const r=canvas.getBoundingClientRect();return [(e.clientX-r.left)*600/r.width,(e.clientY-r.top)*200/r.height];};
 canvas.addEventListener('pointerdown',e=>{e.preventDefault();canvas.setPointerCapture(e.pointerId);drawing=true;ctx.beginPath();ctx.moveTo(...point(e));});
 canvas.addEventListener('pointermove',e=>{if(drawing){ctx.lineTo(...point(e));ctx.stroke();ink=true;ready=false;}});
 canvas.addEventListener('pointerup',()=>{drawing=false;});canvas.addEventListener('pointercancel',()=>{drawing=false;});
 document.getElementById('clear-signature').addEventListener('click',clear);
 form.addEventListener('submit',e=>{
  if(ready)return;
  e.preventDefault();
  if(!ink){document.getElementById('signature-error').textContent='Draw your signature before submitting.';return;}
  canvas.toBlob(blob=>{
   if(!blob)return;
   const transfer=new DataTransfer();transfer.items.add(new File([blob],'signature.png',{type:'image/png'}));
   document.getElementById('signature-file').files=transfer.files;ready=true;form.requestSubmit();
  },'image/png');
 });
})();
