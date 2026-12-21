package hdextended;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.Value;
import lombok.experimental.Accessors;
import net.runelite.api.Client;
import net.runelite.api.GameObject;
import net.runelite.api.ObjectComposition;
import net.runelite.api.Renderable;
import net.runelite.api.Tile;
import net.runelite.api.TileObject;

/** Immutable snapshots from the public RuneLite scene API, on the client thread. */
final class NatureScene {
	enum Kind { TREE, GRASS, SHRUB, FLOWER }
	@Value @Accessors(fluent = true)
	static class Anchor {
		Kind kind;
		float x, y, z, height, radius;
		int seed, lod, color;
	}

	@Value @Accessors(fluent = true)
	static class Snapshot {
		int baseX, baseZ;
		List<Anchor> anchors;
		static final Snapshot EMPTY = new Snapshot(0, 0, List.of());
	}
	private static final int MAX_ANCHORS = 1500;
	private final Client client;
	private final HdExtendedConfig config;
	private final Map<Integer, Species> staticTypes = new HashMap<>();

	@Value
	static class Species {
		static final Species NONE = new Species(null,0);
		Kind kind;
		int color;
	}

	NatureScene(Client client, HdExtendedConfig config) {
		this.client = client;
		this.config = config;
	}

	Snapshot collect() {
		if (config.trees3d() + config.grass3d() + config.plants3d() == 0) return Snapshot.EMPTY;
		var player = client.getLocalPlayer();
		var view = client.getTopLevelWorldView();
		if (player == null || view == null || view.getScene() == null || view.getScene().isInstance())
			return Snapshot.EMPTY;
		var scene = view.getScene();
		var tiles = scene.getTiles();
		int plane = view.getPlane();
		if (tiles == null || plane < 0 || plane >= tiles.length || tiles[plane] == null) return Snapshot.EMPTY;
		var local = player.getLocalLocation();
		if (local == null) return Snapshot.EMPTY;
		int cx = local.getSceneX(), cz = local.getSceneY();
		int radius = Math.max(8, Math.min(28, config.natureDistance()));
		int baseX = scene.getBaseX(), baseZ = scene.getBaseY();
		var anchors = new ArrayList<Anchor>();
		// Visit near tiles first so dense foliage consumes its budget near the player.
		for (int ring = 0; ring <= radius && anchors.size() < MAX_ANCHORS; ring++) {
			for (int x = Math.max(0,cx-ring); x <= Math.min(tiles[plane].length-1,cx+ring); x++) {
				if (tiles[plane][x] == null) continue;
				for (int z = Math.max(0,cz-ring); z <= Math.min(tiles[plane][x].length-1,cz+ring); z++) {
					if (Math.max(Math.abs(x-cx),Math.abs(z-cz)) != ring) continue;
					Tile tile = tiles[plane][x][z];
					if (tile == null || tile.getBridge() != null || anchors.size() >= MAX_ANCHORS) continue;
					int lod = lod(ring, radius);
					boolean occupied = tile.getWallObject() != null || tile.getDecorativeObject() != null;
					GameObject[] objects = tile.getGameObjects();
					if (objects != null) for (GameObject object : objects) {
						if (object == null) continue;
						occupied = true;
						var minimum = object.getSceneMinLocation();
						if (minimum != null && minimum.equals(tile.getSceneLocation()))
							add(anchors, object, object.getRenderable(), baseX, baseZ, lod);
					}
					var ground = tile.getGroundObject();
					if (ground != null) {
						occupied = true;
						add(anchors, ground, ground.getRenderable(), baseX, baseZ, lod);
					}
					// Spawn only sparse cosmetic blades on existing, unoccupied green tiles.
					if (!occupied && plane == 0 && lod < 2 && config.grass3d() > 0 && tile.getSceneTilePaint() != null) {
						int rgb = tile.getSceneTilePaint().getRBG();
						int seed = seed(baseX+x,baseZ+z,319);
						if (isGrass(rgb) && Math.floorMod(seed,100) < config.grass3d()) {
							int px = x*128+36+Math.floorMod(seed,56), pz = z*128+36+Math.floorMod(seed>>>8,56);
							float py = view.getTileHeight(px,pz,plane);
							anchors.add(new Anchor(Kind.GRASS,px,py,pz,22,26,seed,lod,rgb));
						}
					}
				}
			}
		}
		return new Snapshot(baseX*128,baseZ*128,List.copyOf(anchors));
	}

	private void add(List<Anchor> anchors, TileObject object, Renderable model, int baseX, int baseZ, int lod) {
		if (model == null || anchors.size() >= MAX_ANCHORS) return;
		Species species = species(object.getId());
		Kind kind = species.kind;
		if (kind == null) return;
		int intensity = kind == Kind.TREE ? config.trees3d() : kind == Kind.GRASS ? config.grass3d() : config.plants3d();
		if (intensity <= 0) return;
		int seed = seed(baseX*128+object.getX(),baseZ*128+object.getY(),object.getId());
		float height = Math.max(24,Math.min(kind == Kind.TREE ? 620 : 112,model.getModelHeight()));
		if (kind == Kind.TREE && height < 90) return;
		if (kind == Kind.GRASS) height = Math.min(42,height);
		float radius = kind == Kind.TREE ? Math.max(35,Math.min(145,height*.30f)) :
			Math.max(12,Math.min(54,height*.48f));
		anchors.add(new Anchor(kind,object.getX(),object.getZ(),object.getY(),height,radius,seed,lod,
			species.color));
	}

	private Species species(int id) {
		Species cached=staticTypes.get(id);
		if (cached!=null) return cached;
		ObjectComposition def=client.getObjectDefinition(id);
		if (def==null) return Species.NONE;
		boolean dynamic=def.getImpostorIds()!=null;
		if (dynamic) def=def.getImpostor();
		if (def==null) return Species.NONE;
		String name=def.getName();
		Kind kind=classify(name);
		Species result=kind==null ? Species.NONE : new Species(kind,kind==Kind.TREE?treeColor(name):0x698c3f);
		if (!dynamic) {
			if (staticTypes.size()>4096) staticTypes.clear();
			staticTypes.put(id,result);
		}
		return result;
	}

	static Kind classify(String value) {
		if (value == null) return null;
		String name = value.toLowerCase(Locale.ROOT).trim();
		if (name.contains("dead") || name.contains("stump") || name.contains("burnt") || name.contains("diseased") ||
			name.contains("fake") || name.contains("sapling") || name.contains("pot")) return null;
		if (name.equals("tree") || name.endsWith(" tree")) return Kind.TREE;
		if (name.equals("grass") || name.equals("tall grass") || name.equals("long grass")) return Kind.GRASS;
		if (name.equals("bush") || name.endsWith(" bush") || name.equals("shrub")) return Kind.SHRUB;
		if (name.equals("flowers") || name.equals("flower") || name.endsWith(" flowers") ||
			name.equals("rose") || name.equals("roses")) return Kind.FLOWER;
		return null;
	}

	private static int treeColor(String name) {
		String lower=name.toLowerCase(Locale.ROOT);
		if (lower.contains("magic")) return 0x407d86;
		if (lower.contains("willow")) return 0x688c39;
		if (lower.contains("yew") || lower.contains("evergreen")) return 0x426b43;
		if (lower.contains("maple")) return 0x927746;
		return 0x577638;
	}

	static boolean isGrass(int rgb) {
		int r=(rgb>>16)&255, g=(rgb>>8)&255, b=rgb&255;
		return g>r+8 && g>b+15 && g>40 && r>b-8;
	}

	static int lod(int distance, int radius) {
		return distance*3 <= radius ? 0 : distance*3 <= radius*2 ? 1 : 2;
	}

	private static int seed(int x,int z,int id) {
		int h=x*73856093 ^ z*19349663 ^ id*83492791;
		h ^= h >>> 16;
		h *= 0x7feb352d;
		return h ^ h >>> 15;
	}
}
