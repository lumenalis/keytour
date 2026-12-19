/* Test APK only: deterministic map API double; no AMap network/authentication or real tiles. */
window.fixtureCalls={center:0,convert:0};
window.AMap={
 Map:function(id,options){
  const box=document.getElementById(id);box.style.background='#ced9d2';box.innerHTML='<div style="position:absolute;top:45%;left:10%;font:18px sans-serif">测试底图 · 非真实高德地图</div>';
  this.on=function(name,cb){if(name==='complete')setTimeout(cb,10);};
  this.add=function(marker){this.marker=marker;const dot=document.createElement('div');dot.innerHTML=marker.options.content;dot.style='position:absolute;top:55%;left:45%';dot.id='fixture-marker';box.appendChild(dot);};
  this.setZoomAndCenter=function(){window.fixtureCalls.center++;};this.addControl=function(){};this.destroy=function(){box.innerHTML='';};
 },
 Marker:function(options){this.options=options;this.setMap=function(){const dot=document.getElementById('fixture-marker');if(dot)dot.remove();};},
 Scale:function(){},plugin:function(name,cb){cb();},
 convertFrom:function(point,type,cb){window.fixtureCalls.convert++;setTimeout(function(){cb('complete',{locations:[{getLng:function(){return point[0]+.001;},getLat:function(){return point[1]+.001;}}]});},10);}
};
