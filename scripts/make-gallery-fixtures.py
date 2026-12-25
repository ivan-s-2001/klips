#!/usr/bin/env python3
"""Create six entirely original synthetic thumbnail videos for the Android visual test.
No photos, protected music, user media, or external network resources are used.
"""
from pathlib import Path
from PIL import Image, ImageDraw
import subprocess
import tempfile

OUT = Path(__file__).resolve().parents[1] / "app/src/androidTest/assets/gallery"
OUT.mkdir(parents=True, exist_ok=True)
specs = [
    ("coffee", 180, 320, (101, 63, 39), (218, 172, 119), 2),
    ("road", 320, 180, (50, 86, 118), (248, 174, 123), 3),
    ("lake", 240, 240, (42, 105, 117), (177, 229, 211), 2),
    ("window", 180, 320, (29, 34, 66), (111, 95, 155), 2),
    ("park", 320, 180, (61, 110, 75), (224, 214, 137), 3),
    ("city", 240, 240, (33, 40, 78), (118, 110, 167), 2),
]
for index, (name,w,h,c1,c2,duration) in enumerate(specs):
    im=Image.new("RGB",(w,h),c1)
    d=ImageDraw.Draw(im)
    for y in range(h):
        t=y/max(h-1,1)
        color=tuple(round(a+(b-a)*t) for a,b in zip(c1,c2))
        d.line((0,y,w,y),fill=color)
    def rect(x0,y0,x1,y1,color,rounding=0):
        b=tuple(int(x) for x in (x0*w,y0*h,x1*w,y1*h))
        d.rounded_rectangle(b,radius=rounding,fill=color)
    def circle(x,y,r,color):
        r=int(r*min(w,h));x=int(x*w);y=int(y*h)
        d.ellipse((x-r,y-r,x+r,y+r),fill=color)
    if name=="coffee":
        rect(0,.64,1,1,(99,63,44)); rect(.18,.37,.77,.71,(253,238,217),15)
        d.ellipse((int(.22*w),int(.34*h),int(.73*w),int(.45*h)),fill=(70,36,23))
        d.arc((int(.62*w),int(.43*h),int(.92*w),int(.66*h)),15,345,fill=(253,238,217),width=10)
        d.ellipse((int(.1*w),int(.67*h),int(.9*w),int(.77*h)),outline=(238,198,150),width=4)
    elif name=="road":
        circle(.70,.27,.15,(255,213,128)); d.polygon([(0,h*.72),(w*.23,h*.4),(w*.55,h*.77),(w*.77,h*.48),(w,h*.78),(w,h),(0,h)],fill=(53,74,89))
        d.polygon([(w*.48,h*.53),(w*.65,h),(w*.26,h)],fill=(36,40,47))
        d.line((w*.49,h*.64,w*.47,h*.95),fill=(234,215,158),width=4)
    elif name=="lake":
        circle(.72,.23,.13,(242,235,185))
        d.polygon([(0,h*.50),(w*.27,h*.18),(w*.53,h*.49),(w*.78,h*.24),(w,h*.52)],fill=(59,112,115))
        rect(0,.52,1,1,(73,145,159))
        for n in range(7):
            y=int(h*(.60+n*.05)); d.line((w*.14+n*2,y,w*.76-n*2,y),fill=(149,204,205),width=2)
    elif name=="window":
        rect(.12,.18,.88,.79,(225,192,132),12)
        rect(.18,.22,.82,.74,(30,43,76),8); circle(.64,.35,.13,(253,225,171))
        rect(.48,.22,.52,.74,(229,194,136)); rect(.18,.46,.82,.49,(229,194,136))
        rect(0,.81,1,1,(55,47,63))
    elif name=="park":
        circle(.78,.25,.13,(245,217,141)); rect(0,.70,1,1,(95,135,96))
        for x,yy in ((.16,.52),(.36,.43),(.64,.55),(.86,.43)):
            rect(x-.025,yy,x+.025,.82,(112,76,51))
            circle(x,yy,.17,(42,101,67)); circle(x+.06,yy+.05,.12,(67,132,78))
        d.polygon([(w*.40,h*.70),(w*.60,h*.70),(w*.88,h),(w*.15,h)],fill=(217,193,137))
    else:
        circle(.74,.25,.14,(242,212,162))
        for x,y,width in ((.05,.48,.21),(.28,.29,.2),(.51,.43,.22),(.77,.35,.17)):
            rect(x,y,x+width,.96,(28,40,64),4)
            for row in range(4):
                for col in range(2):
                    yy=y+.07+row*.1; xx=x+.05+col*.073
                    if yy<.90: rect(xx,yy,xx+.032,yy+.041,(248,190,103),1)
    with tempfile.TemporaryDirectory() as t:
        frame=Path(t)/"frame.png"; im.save(frame)
        out=OUT/(name+".mp4")
        subprocess.run(["ffmpeg","-v","error","-y","-loop","1","-framerate","12","-i",str(frame),
                        "-f","lavfi","-i",f"sine=frequency={330+index*61}:sample_rate=44100",
                        "-t",str(duration),"-c:v","libx264","-preset","ultrafast","-crf","25","-pix_fmt","yuv420p",
                        "-c:a","aac","-b:a","32k","-movflags","+faststart",str(out)],check=True)
        print(out.name,out.stat().st_size,"bytes")
