'use strict';
class Spectrum {
 constructor(n){
  this.n=n;this.re=new Float64Array(n);this.im=new Float64Array(n);
  this.c=Float64Array.from(this.re,(_,i)=>Math.cos(2*Math.PI*i/n));
  this.s=Float64Array.from(this.re,(_,i)=>Math.sin(2*Math.PI*i/n));
  this.rev=Int32Array.from(this.re,(_,i)=>{
   let r=0;for(let j=1;j<n;j*=2){r=2*r+(i&1);i>>=1}return r
  })
 }
 run(a,pos){
  const {n,re,im,c,s,rev}=this;im.fill(0);
  for(let i=0;i<n;i++)re[rev[i]]=a[pos+i]*(.5-.5*c[i]);
  for(let m=1;m<n;m*=2)for(let j=0;j<n;j+=2*m)for(let k=0;k<m;k++){
   let x=j+k,y=x+m,p=k*n/(2*m),u=re[y]*c[p]+im[y]*s[p],v=im[y]*c[p]-re[y]*s[p];
   re[y]=re[x]-u;im[y]=im[x]-v;re[x]+=u;im[x]+=v
  }
  for(let i=0;i<n/2;i++)re[i]=Math.sqrt(re[i]*re[i]+im[i]*im[i]);
  return re
 }
}
