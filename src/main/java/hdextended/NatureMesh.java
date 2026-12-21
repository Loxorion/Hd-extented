package hdextended;

import java.util.Arrays;
import java.util.Random;
import lombok.Value;

/** Original procedural triangle meshes in scene coordinates (Y points down). */
final class NatureMesh {
	static final int STRIDE = 10;
	private static final int MAX_VERTICES = 150_000;
	private float[] data = new float[16384];
	private int used;

	@Value
	static class V {
		float x,y,z;
		V add(float a,float b,float c) { return new V(x+a,y+b,z+c); }
		V sub(V b) { return new V(x-b.x,y-b.y,z-b.z); }
		V cross(V b) { return new V(y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x); }
		V unit() {
			float length=(float)Math.sqrt(x*x+y*y+z*z);
			return length>0.0001f ? new V(x/length,y/length,z/length) : new V(0,-1,0);
		}
	}
	static float[] build(NatureScene.Snapshot snapshot, int trees, int grass, int plants) {
		var mesh = new NatureMesh();
		for (NatureScene.Anchor a : snapshot.anchors()) {
			if (mesh.used >= (MAX_VERTICES-3000)*STRIDE) break;
			int quality = a.kind()==NatureScene.Kind.TREE ? trees : a.kind()==NatureScene.Kind.GRASS ? grass : plants;
			if (quality <= 0) continue;
			mesh.anchor(a,quality);
		}
		return Arrays.copyOf(mesh.data,mesh.used);
	}

	private void triangle(V a,V b,V c,int color,float shade,float wa,float wb,float wc) {
		if (used+STRIDE*3 > MAX_VERTICES*STRIDE) return;
		if (used+STRIDE*3 > data.length) data=Arrays.copyOf(data,Math.min(MAX_VERTICES*STRIDE,data.length*2));
		V normal=b.sub(a).cross(c.sub(a)).unit();
		vertex(a,normal,color,shade,wa);
		vertex(b,normal,color,shade,wb);
		vertex(c,normal,color,shade,wc);
	}

	private void vertex(V p,V n,int color,float shade,float wind) {
		data[used++]=p.x; data[used++]=p.y; data[used++]=p.z;
		data[used++]=n.x; data[used++]=n.y; data[used++]=n.z;
		data[used++]=((color>>16)&255)/255f*shade;
		data[used++]=((color>>8)&255)/255f*shade;
		data[used++]=(color&255)/255f*shade;
		data[used++]=wind;
	}

	private void anchor(NatureScene.Anchor a,int quality) {
		Random random=new Random(a.seed());
		V root=new V(a.x(),a.y(),a.z());
		float h=a.height(), radius=a.radius();
		int detail=2-a.lod();
		switch (a.kind()) {
			case TREE:
				// Radial branches extend existing crowns. Small pointed leaves
				// use two angled faces, with independent size and orientation.
				int branches=Math.max(2,2+detail+quality/30);
				for (int i=0;i<branches;i++) {
					float angle=(float)(i*6.283185307/branches+random.nextFloat()*.48f);
					float spread=radius*(.65f+random.nextFloat()*.55f);
					V base=root.add(0,-h*(.42f+random.nextFloat()*.15f),0);
					V end=root.add(cos(angle)*spread,-h*(.70f+random.nextFloat()*.26f),sin(angle)*spread);
					branch(base,end,Math.max(2f,h*.012f),detail==0?4:6);
					int count=Math.max(3,(5+quality/8)*(detail+1)/2);
					for (int j=0;j<count;j++) {
						float theta=random.nextFloat()*6.283185f;
						float offset=radius*(.1f+random.nextFloat()*.54f);
						V p=end.add(cos(theta)*offset,(random.nextFloat()-.5f)*radius*.95f,sin(theta)*offset);
						if (detail > 0 && j % 3 == 0)
							branch(end,p,Math.max(.6f,h*.0032f),4);
						leaf(p,radius*(.17f+random.nextFloat()*.16f),theta,a.color(),random);
					}
				}
				break;
			case GRASS:
				int blades=Math.max(2,(3+quality/8)*(detail+1)/2);
				for (int i=0;i<blades;i++) {
					float angle=random.nextFloat()*6.283185f;
					float distance=radius*(.15f+random.nextFloat()*.75f);
					V p=root.add(cos(angle)*distance,-1,sin(angle)*distance);
					blade(p,h*(.45f+random.nextFloat()*.58f),Math.max(1.2f,h*.09f),angle,a.color(),random);
				}
				break;
			case SHRUB:
			case FLOWER:
				int stems=Math.max(2,(3+quality/12)*(detail+1)/2);
				for (int i=0;i<stems;i++) {
					float angle=random.nextFloat()*6.283185f;
					float distance=radius*(.15f+random.nextFloat()*.75f);
					V p=root.add(cos(angle)*distance,-1,sin(angle)*distance);
					float stemHeight=h*(.45f+random.nextFloat()*.5f);
					blade(p,stemHeight,2,angle,0x567b39,random);
					V tip=p.add(cos(angle)*stemHeight*.15f,-stemHeight,sin(angle)*stemHeight*.15f);
					leaf(tip.add(0,stemHeight*.25f,0),Math.max(6,h*.27f),angle,0x507b33,random);
					if (a.kind()==NatureScene.Kind.FLOWER) {
						int color=(a.seed()&1)==0?0xe9d3a6:0xd9b8e1;
						for(int j=0;j<5;j++) leaf(tip,Math.max(5,h*.15f),angle+j*1.256637f,color,random);
					} else {
						leaf(tip,Math.max(7,h*.32f),angle+1.57f,0x648d3d,random);
					}
				}
				break;
		}
	}

	private void branch(V from,V to,float radius,int sides) {
		V along=to.sub(from).unit();
		V u=along.cross(new V(0,-1,0)).unit();
		V v=along.cross(u).unit();
		for(int i=0;i<sides;i++) {
			float a=i*6.283185f/sides,b=(i+1)*6.283185f/sides;
			V p=from.add(radius*(u.x*cos(a)+v.x*sin(a)),radius*(u.y*cos(a)+v.y*sin(a)),radius*(u.z*cos(a)+v.z*sin(a)));
			V q=from.add(radius*(u.x*cos(b)+v.x*sin(b)),radius*(u.y*cos(b)+v.y*sin(b)),radius*(u.z*cos(b)+v.z*sin(b)));
			float taper=radius*.28f;
			V r=to.add(taper*(u.x*cos(a)+v.x*sin(a)),taper*(u.y*cos(a)+v.y*sin(a)),taper*(u.z*cos(a)+v.z*sin(a)));
			V s=to.add(taper*(u.x*cos(b)+v.x*sin(b)),taper*(u.y*cos(b)+v.y*sin(b)),taper*(u.z*cos(b)+v.z*sin(b)));
			triangle(p,q,r,0x796044,.9f,0,0,.18f);
			triangle(r,q,s,0x796044,.92f,.18f,0,.18f);
		}
	}

	private void leaf(V p,float size,float angle,int color,Random random) {
		float dx=cos(angle),dz=sin(angle),bend=(random.nextFloat()-.3f)*size;
		V tip=p.add(dx*size,bend,dz*size);
		V back=p.add(-dx*size*.32f,0,-dz*size*.32f);
		V left=p.add(-dz*size*.32f,0,dx*size*.32f);
		V right=p.add(dz*size*.32f,0,-dx*size*.32f);
		V mid=p.add(0,-size*.19f,0);
		float tint=.76f+random.nextFloat()*.35f;
		triangle(back,left,mid,color,tint,.35f,.65f,.55f);
		triangle(mid,left,tip,color,tint,.55f,.65f,1);
		triangle(back,mid,right,color,tint*.93f,.35f,.55f,.65f);
		triangle(mid,tip,right,color,tint*.93f,.55f,1,.65f);
	}

	private void blade(V p,float height,float width,float angle,int color,Random random) {
		float dx=cos(angle),dz=sin(angle);
		V l=p.add(-dz*width,0,dx*width),r=p.add(dz*width,0,-dx*width);
		V m=p.add(dx*height*.12f,-height*.52f,dz*height*.12f);
		V ml=m.add(-dz*width*.56f,0,dx*width*.56f),mr=m.add(dz*width*.56f,0,-dx*width*.56f);
		V tip=p.add(dx*height*.32f,-height,dz*height*.32f);
		float shade=.76f+random.nextFloat()*.35f;
		triangle(l,r,ml,color,shade*.82f,0,0,.45f);
		triangle(ml,r,mr,color,shade*.82f,.45f,0,.45f);
		triangle(ml,mr,tip,color,shade,.45f,.45f,1);
	}

	private static float cos(float value) { return (float)Math.cos(value); }
	private static float sin(float value) { return (float)Math.sin(value); }
}
