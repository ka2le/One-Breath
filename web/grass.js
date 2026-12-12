// Match Nature.kt's two-tone, mirrored bed of grass behind the native tab bar.
const blades = [
  [110,540,100,420,140,330,70,270,56,0,1],
  [190,540,200,400,300,330,380,260,60,1,-1],
  [250,540,250,380,330,240,430,230,66,2,-1],
  [330,540,330,430,380,380,460,360,52,0,-1],
  [160,540,160,400,210,270,300,180,64,3,-1],
  [300,560,300,470,330,430,400,420,46,1,-1],
  [70,560,70,460,40,400,10,360,50,1,1],
  [400,560,404,470,440,430,500,420,44,3,-1],
  [226,560,230,440,190,330,150,300,52,2,1],
];
export function grass(canvas) {
  const scale = 200 / 370, ctx = canvas.getContext("2d");
  let moving = false, previous = 0;
  function paint(time) {
    if (moving) requestAnimationFrame(paint);
    if (time && time - previous < 60) return;
    previous = time || 0;
    canvas.width = canvas.clientWidth * 2;
    canvas.height = 200;
    ctx.scale(scale,scale);
    ctx.translate(-70,-162);
    for(let i=0; i*400*scale<canvas.width+70*scale; i++){
      ctx.save();
      if (i%2) {ctx.translate(512,0);ctx.scale(-1,1);}
      blades.forEach(([x,y,a,b,c,d,e,f,w,tone,side],j)=>{
        const sway = moving ? 9 * Math.sin((time||0)*Math.PI/3500+i+j*1.3) : 0;
        const path = new Path2D();
        path.moveTo(x-side*w/2,y);
        path.bezierCurveTo(a-side*w/3,b,c+sway/2-side*w/5,d,e+sway,f);
        path.bezierCurveTo(c+sway/2+side*w/5,d,a+side*w/3,b,x+side*w/2,y);
        ctx.fillStyle = ["#3e5a47","#4c6b55","#5e7f66","#56775e"][tone];
        ctx.fill(path);
        path.lineTo(x,y);
        path.bezierCurveTo(a,b,c+sway/2,d,e+sway,f);
        const shade = ctx.createLinearGradient(x,y,e,f);
        shade.addColorStop(.25,"#0000");
        shade.addColorStop(.8,"#0004");
        ctx.fillStyle = shade;
        ctx.fill(path,"evenodd");
      });
      ctx.restore();
      ctx.translate(400,0);
    }
  }
  new ResizeObserver(()=>{if(!moving)paint();}).observe(canvas);
  return active => {
    const next = active && !matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (moving !== next) { moving = next; paint(); }
  };
}
