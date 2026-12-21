package hdextended;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import net.runelite.api.*;
import net.runelite.api.coords.LocalPoint;

public class NatureMeshTest {
	@Test public void meshHasRealTrianglesAndReducesLod() {
		for (var kind : NatureScene.Kind.values()) {
			var near=new NatureScene.Anchor(kind,128,0,128,200,65,43,0,0x698c3f);
			var far=new NatureScene.Anchor(kind,128,0,128,200,65,43,2,0x698c3f);
			float[] a=NatureMesh.build(new NatureScene.Snapshot(0,0,List.of(near)),100,100,100);
			float[] b=NatureMesh.build(new NatureScene.Snapshot(0,0,List.of(far)),100,100,100);
			assertTrue(kind.name(),a.length>b.length && b.length>0);
			assertEquals(0,a.length%(NatureMesh.STRIDE*3));
			assertArrayEquals(a,NatureMesh.build(new NatureScene.Snapshot(0,0,List.of(near)),100,100,100),0f);
			assertEquals(0,NatureMesh.build(new NatureScene.Snapshot(0,0,List.of(near)),0,0,0).length);
			for (float value:a) assertTrue(Float.isFinite(value));
		}
	}
	@Test public void collectsRecognizedObjectsFromPublicScene() {
		Client client=mock(Client.class);
		Player player=mock(Player.class);
		WorldView view=mock(WorldView.class);
		Scene scene=mock(Scene.class);
		Tile tile=mock(Tile.class);
		GameObject tree=mock(GameObject.class);
		Renderable model=mock(Renderable.class);
		ObjectComposition def=mock(ObjectComposition.class);
		when(client.getLocalPlayer()).thenReturn(player);
		when(client.getTopLevelWorldView()).thenReturn(view);
		when(view.getScene()).thenReturn(scene);
		when(player.getLocalLocation()).thenReturn(new LocalPoint(64,64));
		when(scene.getTiles()).thenReturn(new Tile[][][]{{{tile}}});
		when(scene.getBaseX()).thenReturn(3200);
		when(scene.getBaseY()).thenReturn(3200);
		when(tile.getSceneLocation()).thenReturn(new Point(0,0));
		when(tile.getGameObjects()).thenReturn(new GameObject[]{tree});
		when(tree.getSceneMinLocation()).thenReturn(new Point(0,0));
		when(tree.getRenderable()).thenReturn(model);
		when(tree.getId()).thenReturn(123);
		when(model.getModelHeight()).thenReturn(250);
		when(client.getObjectDefinition(123)).thenReturn(def);
		when(def.getId()).thenReturn(123);
		when(def.getName()).thenReturn("Oak tree");
		var snapshot=new NatureScene(client,new HdExtendedConfig() {}).collect();
		assertEquals(1,snapshot.anchors().size());
		assertEquals(3200*128,snapshot.baseX());
		assertEquals(NatureScene.Kind.TREE,snapshot.anchors().get(0).kind());
		assertEquals(250f,snapshot.anchors().get(0).height(),0f);
		when(scene.isInstance()).thenReturn(true);
		assertTrue(new NatureScene(client,new HdExtendedConfig() {}).collect().anchors().isEmpty());
	}

	@Test public void classificationExcludesStumpsAndWater() {
		assertEquals(NatureScene.Kind.TREE,NatureScene.classify("Oak tree"));
		assertNull(NatureScene.classify("Dead tree"));
		assertNull(NatureScene.classify("Tree stump"));
		assertTrue(NatureScene.isGrass(0x567a36));
		assertFalse(NatureScene.isGrass(0x4278ac));
		assertEquals(0,NatureScene.lod(4,18));
		assertEquals(2,NatureScene.lod(18,18));
	}
}
