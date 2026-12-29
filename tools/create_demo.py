from PIL import Image, ImageDraw, ImageFont, ImageFilter
import imageio_ffmpeg, math, subprocess
W,H,FPS,N=1280,720,24,12*24
out='assets/motion-graphics-demo.mp4'
font='/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'; bold='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
f_big=ImageFont.truetype(bold,104); f_mid=ImageFont.truetype(bold,52); f_sm=ImageFont.truetype(font,22); f_micro=ImageFont.truetype(bold,15)
enc=imageio_ffmpeg.write_frames(out,(W,H),fps=FPS,codec='libx264',quality=8,macro_block_size=1,output_params=['-pix_fmt','yuv420p','-movflags','+faststart'])
enc.send(None)
def ease(x): x=max(0,min(1,x)); return x*x*(3-2*x)
def draw_frame(i):
 t=i/FPS
 # deep ink with luminous radial gradients
 im=Image.new('RGB',(W,H),(8,12,24)); px=im.load()
 for y in range(0,H,4):
  for x in range(0,W,4):
   a=math.exp(-(((x-(980+100*math.sin(t*.45)))/500)**2+((y-250)/420)**2))*0.22
   b=math.exp(-(((x-200)/380)**2+((y-650)/300)**2))*0.12
   c=(8+int(10*a),12+int(46*a+20*b),24+int(100*a+50*b))
   for yy in range(y,min(y+4,H)):
    for xx in range(x,min(x+4,W)): px[xx,yy]=c
 d=ImageDraw.Draw(im,'RGBA')
 # orbital rings and grid
 for j in range(5):
  r=160+j*44
  d.arc((850-r,280-r,850+r,280+r),int(t*28+j*33)%360,int(t*28+j*33)%360+210,fill=(91,225,255,32),width=1)
 for x in range(0,W,80): d.line((x,0,x,H),fill=(145,190,255,8),width=1)
 for y in range(0,H,80): d.line((0,y,W,y),fill=(145,190,255,8),width=1)
 # timeline and progress indicator
 d.rounded_rectangle((70,640,1210,643),radius=2,fill=(255,255,255,35)); d.rounded_rectangle((70,640,70+int(1140*t/12),643),radius=2,fill=(68,234,209,230))
 d.text((70,668),'STUDIO  /  MOTION SYSTEMS',font=f_micro,fill=(158,182,214,220)); d.text((1087,668),'DEMO  •  2025',font=f_micro,fill=(158,182,214,220))
 # accent pill
 d.rounded_rectangle((75,74,260,108),radius=17,fill=(55,230,207,24),outline=(55,230,207,100),width=1)
 d.ellipse((90,86,100,96),fill=(55,230,207,255)); d.text((111,82),'DESIGN IN MOTION',font=f_micro,fill=(180,255,245,245))
 if t<3.8:
  q=ease((t-.3)/.9)
  d.text((70+int(44*(1-q)),190),'IDEAS,',font=f_big,fill=(245,248,255,int(255*q)))
  d.text((70+int(44*(1-q)),302),'IN MOTION.',font=f_big,fill=(67,237,214,int(255*q)))
  d.text((78,456),'A study in light, rhythm and intentional design.',font=f_sm,fill=(178,195,218,220))
 elif t<7.5:
  q=ease((t-3.8)/.7)
  d.text((78,195),'01',font=f_sm,fill=(69,238,214,245)); d.text((78,247),'SHAPE THE',font=f_mid,fill=(245,248,255,int(255*q))); d.text((78,310),'SIGNAL',font=f_mid,fill=(245,248,255,int(255*q)))
  d.text((80,405),'Clarity comes from what you leave out.',font=f_sm,fill=(178,195,218,220))
  # animated waveform motif
  for k in range(44):
   x=710+k*11; h=18+int(75*(.5+.5*math.sin(k*.37-t*3)))
   d.rounded_rectangle((x,355-h//2,x+4,355+h//2),radius=2,fill=(66,232,211,130+int(100*math.sin(k*.1)**2)))
 else:
  q=ease((t-7.5)/.7)
  d.text((78,225),'MAKE IT',font=f_mid,fill=(245,248,255,int(255*q))); d.text((78,288),'MATTER.',font=f_big,fill=(67,237,214,int(255*q)))
  d.text((82,432),'CONCEPT  /  MOTION  /  IMPACT',font=f_sm,fill=(178,195,218,220))
  # orbiting accent dot
  x=900+170*math.cos(t*1.2); y=300+170*math.sin(t*1.2)
  d.ellipse((x-12,y-12,x+12,y+12),fill=(67,237,214,230)); d.ellipse((x-32,y-32,x+32,y+32),outline=(67,237,214,70),width=2)
 # top-right code
 d.text((1060,78),'MOTION / 001',font=f_micro,fill=(164,185,215,190))
 return im
for i in range(N): enc.send(im2bytes:=draw_frame(i).tobytes())
enc.close()
print(out)
