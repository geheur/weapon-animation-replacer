package com.weaponanimationreplacer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonSerializer;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;
import com.google.inject.Provides;
import com.weaponanimationreplacer.AnimationSet.GfxSlots;
import com.weaponanimationreplacer.ChatBoxFilterableSearch.SelectionResult;
import static com.weaponanimationreplacer.Constants.NegativeIdsMap.HIDE_SLOT;
import static com.weaponanimationreplacer.Constants.NegativeIdsMap.SHOW_SLOT;
import static com.weaponanimationreplacer.Constants.WEAPON_SLOT;
import static com.weaponanimationreplacer.Constants.mapNegativeId;
import com.weaponanimationreplacer.PartyInterface.PartyMemberData;
import com.weaponanimationreplacer.Swap.AnimationReplacement;
import com.weaponanimationreplacer.Swap.AnimationType;
import static com.weaponanimationreplacer.Swap.AnimationType.ALL;
import static com.weaponanimationreplacer.Swap.AnimationType.ATTACK;
import com.weaponanimationreplacer.Swap.SoundSwap;
import static com.weaponanimationreplacer.WeaponAnimationReplacerPlugin.SearchType.MODEL_SWAP;
import static com.weaponanimationreplacer.WeaponAnimationReplacerPlugin.SearchType.SPELL_R;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.inject.Inject;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Actor;
import net.runelite.api.ActorSpotAnim;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.JagexColor;
import net.runelite.api.Model;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import static net.runelite.api.PlayerComposition.ITEM_OFFSET;
import net.runelite.api.Projectile;
import net.runelite.api.RuneLiteObject;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.AnimationChanged;
import net.runelite.api.events.AreaSoundEffectPlayed;
import net.runelite.api.events.ClientTick;
import net.runelite.api.events.CommandExecuted;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.GraphicsObjectCreated;
import net.runelite.api.events.InteractingChanged;
import net.runelite.api.events.PlayerChanged;
import net.runelite.api.events.PlayerDespawned;
import net.runelite.api.events.PlayerSpawned;
import net.runelite.api.events.SoundEffectPlayed;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.kit.KitType;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.ProfileChanged;
import net.runelite.client.game.ItemEquipmentStats;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStats;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.game.chatbox.ChatboxPanelManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.ClientUI;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.components.colorpicker.ColorPickerManager;
import net.runelite.client.util.AsyncBufferedImage;
import net.runelite.client.util.ImageUtil;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

@Slf4j
@PluginDescriptor(
        name = "Weapon/Gear/Anim Replacer",
        description = "replace weapon animations (stand,walk,run,attack) with other ones. Config is in a plugin panel.",
        tags = {"transmog", "fashionscape"}
)
public class WeaponAnimationReplacerPlugin extends Plugin {

	public static final String GROUP_NAME = "WeaponAnimationReplacer";

	private static final String TRANSMOG_SET_KEY = "transmogSets";

	@Inject Client client;
	@Inject EventBus eventBus;
	@Inject private ChatBoxFilterableSearch itemSearch;
	@Inject private ClientToolbar clientToolbar;
	@Inject ConfigManager configManager;
	@Inject private TransmogrificationManager transmogManager;
	@Inject PartyInterface partyInterface;
	@Inject Gson runeliteGson;
	@Inject ClientUI clientUI;
	@Inject ItemManager itemManager;
	@Inject private SpriteManager spriteManager;
	@Inject ClientThread clientThread;
	@Inject ColorPickerManager colorPickerManager;
	@Inject private ChatboxPanelManager chatboxPanelManager;
	@Inject private WeaponAnimationReplacerConfig config;
	@Inject private OkHttpClient okHttpClient;

	@Getter
	List<TransmogSet> transmogSets = null;

	WeaponAnimationReplacerPluginPanel pluginPanel;
	private NavigationButton navigationButton;

	private List<SoundSwap> soundSwaps = new ArrayList<>();

	int previewItem = -1;
	AnimationReplacements previewAnimationReplacements = null;

	private Gson customGson = null; // Lazy initialized due to timing of @Injected runeliteGson and not being able to use constructor injection.
	@Inject private ScheduledExecutorService executor;

	Gson getGson()
	{
		if (customGson != null) return customGson;

		GsonBuilder gsonBuilder = runeliteGson.newBuilder();

		// Do not serialize empty maps.
		// Map must not use generics or the serializer will not be called.
		gsonBuilder.registerTypeAdapter(new TypeToken<Map>() {}.getType(), new JsonSerializer<Map<?, ?>>() {
			@Override
			public JsonElement serialize(Map<?, ?> map, Type typeOfSrc, JsonSerializationContext context) {
				if (map.isEmpty()) return null;

				JsonObject object = new JsonObject();
				for (Map.Entry<?, ?> entry : map.entrySet())
				{
					JsonElement element = context.serialize(entry.getValue());
					object.add(String.valueOf(entry.getKey()), element);
				}
				return object;
			}
		});
		// Do not serialize empty lists.
		// List must not use generics or the serializer will not be called.
		gsonBuilder.registerTypeAdapter(new TypeToken<List>() {}.getType(), new JsonSerializer<List<?>>() {
			@Override
			public JsonElement serialize(List<?> list, Type typeOfSrc, JsonSerializationContext context) {
				if (list.isEmpty()) return null;

				JsonArray array = new JsonArray();
				for (Object child : list) {
					JsonElement element = context.serialize(child);
					array.add(element);
				}
				return array;
			}
		});
		Type animationSetTypeToken = new TypeToken<AnimationSet>() {}.getType();
		JsonSerializer<AnimationSet> serializer = new JsonSerializer<AnimationSet>() {
			@Override
			public JsonElement serialize(AnimationSet set, Type typeOfSrc, JsonSerializationContext context) {
				return new JsonPrimitive(set.custom ? "usergenerated_" + set.name : set.name);
			}
		};
		gsonBuilder.registerTypeAdapter(animationSetTypeToken, serializer);
		JsonDeserializer<AnimationSet> deserializer = new JsonDeserializer<AnimationSet>() {
			@Override
			public AnimationSet deserialize(JsonElement jsonElement, Type type, JsonDeserializationContext jsonDeserializationContext) throws JsonParseException {
				if (jsonElement instanceof JsonPrimitive && ((JsonPrimitive) jsonElement).isString()) {
					String s = jsonElement.getAsString();
					String newS = renames.get(s);
					if (newS != null) {
						log.debug("updating \"" + s + "\" to \"" + newS + "\"");
						s = newS;
					}
					AnimationSet animationSet = AnimationSet.getAnimationSet(s);
					if (animationSet == null && s.startsWith("usergenerated_")) {
						// we'll replace it later, since we cannot specify which custom animation sets to search.
						return new AnimationSet(s.substring("usergenerated_".length()), false, new int[AnimationType.values().length], true);
					}
					return animationSet;
				} else {
					throw new JsonParseException("animationset is supposed to be a string.");
				}
			}
		};
		gsonBuilder.registerTypeAdapter(animationSetTypeToken, deserializer);
		gsonBuilder.registerTypeAdapter(new TypeToken<AnimationType>(){}.getType(), (JsonDeserializer<AnimationType>) (jsonElement, type, jsonDeserializationContext) -> {
			// there used to be an object here instead of just the enum.
			if (jsonElement instanceof JsonObject) {
				jsonElement = ((JsonObject) jsonElement).get("type");
			}
			return AnimationType.valueOf(jsonElement.getAsString());
		});

		customGson = gsonBuilder.create();
		return customGson;
	}

	@Override
    protected void startUp()
    {
		clientThread.invokeLater(() -> {
			transmogManager.startUp();
			eventBus.register(transmogManager);
			if (config.partyShare()) {
				partyInterface.startUp();
				eventBus.register(partyInterface);
			}

			loadAndUpdateData();
			reloadTransmogSetsFromConfig();

			// record player's untransmogged state.
			if (client.getGameState() == GameState.LOGGED_IN) {
				onPlayerChanged(new PlayerChanged(client.getLocalPlayer()));
			}

			previewItem = -1;

			if (client.getGameState().getState() >= GameState.LOGIN_SCREEN.getState())
			{
				showSidePanel(!config.hideSidePanel());
			}
		});
	}

	private void loadAndUpdateData()
	{
		boolean updateLocalData = false;
		boolean loadingFailure = false;

		Constants.Data bundledData = Constants.getBundledData(runeliteGson);
//		Constants.loadData(bundledData);

		// check filesystem.
		Constants.Data localData = null;
		try {
			byte[] bytes = Files.readAllBytes(Paths.get(System.getProperty("user.home"), ".runelite", "weaponanimationreplacerdata.json"));
			localData = runeliteGson.fromJson(new String(bytes), Constants.Data.class);
		}
		catch (FileNotFoundException | NoSuchFileException e) {
			updateLocalData = true; // This'll make it easy for people to edit if they want to.
		}
		catch (IOException | JsonSyntaxException e) {
			loadingFailure = true;
			clientThread.invoke(() -> client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "Weapon/Gear/Anim Replacer: Couldn't load local data, see logs for more info.", ""));
			log.error("Couldn't load local data", e);
		}

		if (updateLocalData || bundledData.version > localData.version) {
			try {
				Files.write(Paths.get(System.getProperty("user.home"), ".runelite", "weaponanimationreplacerdata.json"), runeliteGson.toJson(bundledData).getBytes());
			}
			catch (IOException e) {
				log.error("weapon animation replacer", e);
			}
			localData = bundledData;
			log.info("updated local data.");
		}

		Constants.loadData(loadingFailure ? bundledData : localData);

		if (loadingFailure) return; // don't bother updating from online if we already have a broken thing.

		int localVersion = localData.version;
		executor.submit(() -> {
			try (Response res = okHttpClient.newCall(new Request.Builder().url("https://raw.githubusercontent.com/geheur/weapon-animation-replacer/master/src/main/resources/com/weaponanimationreplacer/dataversion.json").build()).execute()) {
				if (res.code() != 200) {
					log.error("Response code " + res.code());
					return;
				}

				String requestBody = res.body().string();
				int onlineVersion = Integer.parseInt(requestBody.trim());
				log.info("online version is " + onlineVersion + ", local version is " + localVersion);
				if (onlineVersion <= localVersion) return;

				try (Response res2 = okHttpClient.newCall(new Request.Builder().url("https://raw.githubusercontent.com/geheur/weapon-animation-replacer/master/src/main/resources/com/weaponanimationreplacer/data.json").build()).execute()) {
					String response = res2.body().string();
					Constants.Data onlineData = runeliteGson.fromJson(response, Constants.Data.class);
					if (onlineData.version != onlineVersion) {
						log.warn("online versions do not match.");
						return;
					}

					try {
						Files.write(Paths.get(System.getProperty("user.home"), ".runelite", "weaponanimationreplacerdata.json"), runeliteGson.toJson(onlineData).getBytes());
					} catch (IOException e) {
						log.error("weapon animation replacer", e);
					}
					clientThread.invokeLater(() -> {
						Constants.loadData(onlineData);
						reloadTransmogSetsFromConfig();
						SwingUtilities.invokeLater(() -> {
							if (pluginPanel != null) pluginPanel.rebuild();
						});
					});
				}
			} catch (IOException | JsonSyntaxException e) {
				log.error("error loading online data", e);
			}
		});
	}

	private void migrate()
	{
		String serialVersionString = configManager.getConfiguration(GROUP_NAME, "serialVersion");
		int serialVersion = serialVersionString != null ? Integer.parseInt(serialVersionString) : -1;

		if (serialVersion == -1) {
			// I did a big format change at some point, this handles that.
			if (configManager.getConfiguration("WeaponAnimationReplacer", TRANSMOG_SET_KEY) == null)
			{
				String configuration = configManager.getConfiguration("WeaponAnimationReplacer", "rules");
				if (configuration == null) return; // do nothing. No existing rules, nothing to convert to new format.

				List<TransmogSet> transmogSets = migrate(configuration);

				this.transmogSets = transmogSets;
				saveTransmogSets();
				configManager.setConfiguration(GROUP_NAME, "rulesbackup", configuration); // just in case!
				configManager.unsetConfiguration(GROUP_NAME, "rules");
			}

			// update old stuff for the new sort order and model swap one item per slot.
			updateForSortOrder();
		}

		if (serialVersion <= 1) {
			// I accidentally put the replacement animation as ALL in the auto animation swaps, when it should be null.
			fixBadAutoAnimationReplacements();
		}

		configManager.setConfiguration(GROUP_NAME, "serialVersion", 2);
	}

	private void fixBadAutoAnimationReplacements()
	{
		List<TransmogSet> transmogSets;
		try {
			transmogSets = getTransmogSetsFromConfig();
		} catch (JsonParseException | IllegalStateException e) {
			log.error("issue parsing json: " + configManager.getConfiguration(GROUP_NAME, TRANSMOG_SET_KEY), e);
			return;
		}
		for (TransmogSet transmogSet : transmogSets) {
			for (Swap swap : transmogSet.getSwaps()) {
				for (AnimationReplacement animationReplacement : swap.animationReplacements) {
					if (animationReplacement.animationtypeReplacement != null && !ATTACK.appliesTo(animationReplacement.animationtypeReplacement)) {
						animationReplacement.animationtypeReplacement = null;
					}
				}
			}
		}
		this.transmogSets = transmogSets;
		saveTransmogSets();
	}

	private void updateForSortOrder()
	{
		List<TransmogSet> transmogSets;
		try {
			transmogSets = getTransmogSetsFromConfig();
		} catch (JsonParseException | IllegalStateException e) {
			log.error("issue parsing json: " + configManager.getConfiguration(GROUP_NAME, TRANSMOG_SET_KEY), e);
			return;
		}
		for (TransmogSet transmogSet : transmogSets)
		{
			for (Swap swap : transmogSet.getSwaps())
			{
				swap.updateForSortOrderAndUniqueness(this);
			}
		}
		this.transmogSets = transmogSets;
		saveTransmogSets();
	}

	List<TransmogSet> migrate(String config)
	{
		List<AnimationReplacementRule_OLD> rules = getGson().fromJson(config, new TypeToken<ArrayList<AnimationReplacementRule_OLD>>() {}.getType());
		List<TransmogSet> transmogSets = new ArrayList<>();
		for (AnimationReplacementRule_OLD rule : rules)
		{
			TransmogSet transmogSet = new TransmogSet(
				Collections.singletonList(
					new Swap(
						rule.itemRestrictions.stream().map(r -> r.itemId).collect(Collectors.toList()),
						Collections.singletonList(rule.modelSwap),
						rule.animationReplacements,
						Collections.emptyList(),
						Collections.emptyList(),
						Collections.emptyList())));
			transmogSet.setName(rule.name);
			transmogSets.add(transmogSet);
		}
		return transmogSets;
	}

	@Override
	protected void shutDown() {
		showSidePanel(false);

		clientThread.invokeLater(() -> {
			eventBus.unregister(transmogManager);
			transmogManager.shutDown();
			eventBus.unregister(partyInterface);
			partyInterface.shutDown();
			resetAllPlayers();
			playerData.clear();
		});
    }

	public void leftParty(long memberId) {
		for (Map.Entry<Player, PlayerData> entry : playerData.entrySet()) {
			if (entry.getValue().partyMemberId == memberId) {
//				System.out.println("leftParty " + entry.getValue().player.getName());
				resetPlayer(entry.getValue());
				playerData.remove(entry.getKey());
				return;
			}
		}
	}

	public void partyTransmogReceived(PartyMemberData data, long memberId) {
//		System.out.println("partyTransmogReceived " + ((data == null) ? "null" : (data.playerName + " " + data.transmogSets)));
		if (data.playerName == null || data.transmogSets == null) return; // not usable yet.

		List<PlayerData> pds = getData(data.playerName);
		if (pds.size() > 0) {
			for (PlayerData pd : pds) {
				pd.update(data);
				updateTransmogAndAnimations(pd);
			}
		} else {
			for (Player player : client.getTopLevelWorldView().players()) {
				if (data.playerName.equals(player.getName())) {
					createPlayerData(player, data);
				}
			}
			for (WorldView wv : client.getTopLevelWorldView().worldViews()) {
				for (Player player : wv.players()) {
					if (data.playerName.equals(player.getName())) {
						createPlayerData(player, data);
					}
				}
			}
		}
	}

	public AnimationSet getCustomAnimationSet(String name)
	{
		String s = configManager.getConfiguration(GROUP_NAME, "customAnimationSet" + name);
		if (s == null) return null;
		String[] split = s.split(",");
		int[] ids = new int[AnimationType.values().length];
		for (int i = 0; i < split.length; i++)
		{
			ids[i] = Integer.parseInt(split[i]);
		}
		s = configManager.getConfiguration(GROUP_NAME, "gfxCustomAnimationSet" + name);
		int[] gfxIds = new int[GfxSlots.values().length];
		if (s != null) {
			split = s.split(",");
			for (int i = 0; i < split.length; i++)
			{
				gfxIds[i] = Integer.parseInt(split[i]);
			}
		} else {
			Arrays.fill(gfxIds, -1);
		}
		s = configManager.getConfiguration(GROUP_NAME, "gfxHeightCustomAnimationSet" + name);
		int[] gfxHeightIds = new int[GfxSlots.values().length];
		if (s != null) {
			split = s.split(",");
			for (int i = 0; i < split.length; i++)
			{
				gfxHeightIds[i] = Integer.parseInt(split[i]);
			}
		} else {
			Arrays.fill(gfxHeightIds, -1);
		}
		return new AnimationSet(name, false, ids, gfxIds, gfxHeightIds, true);
	}

	public String createCustomAnimationSetName(String name)
	{
		String s = configManager.getConfiguration(GROUP_NAME, "customAnimationSet" + name);
		if (s == null) {
			return name;
		} else {
			for (int i = 0; i < 100; i++)
			{
				s = configManager.getConfiguration(GROUP_NAME, "customAnimationSet" + name + " " + i);
				if (s == null) {
					return name + " " + i;
				}
			}
		}
		client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "you have too many animationsets with that name", "");
		throw new RuntimeException("you have too many animationsets lol");
	}

	public boolean animationIdCrashes(int id) {
		int[] animIds = client.getIndexConfig().getFileIds(12);
		int start = Math.min(id, animIds.length - 1);
		for (; start >= 0; start--) {
			if (animIds[start] == id) {
				return false;
			} else if (animIds[start] < id) {
				return true;
			}
		}
		return true;
	}

	public void saveCustomAnimationSet(AnimationSet as)
	{
		String s = "";
		for (int animation : as.animations)
		{
			s += animation + ",";
		}
		s = s.substring(0, s.length() - 1);
		configManager.setConfiguration(GROUP_NAME, "customAnimationSet" + as.name, s);
		s = "";
		for (int gfx : as.gfx)
		{
			s += gfx + ",";
		}
		s = s.substring(0, s.length() - 1);
		configManager.setConfiguration(GROUP_NAME, "gfxCustomAnimationSet" + as.name, s);
		s = "";
		for (int gfxHeight : as.gfxHeight)
		{
			s += gfxHeight + ",";
		}
		s = s.substring(0, s.length() - 1);
		configManager.setConfiguration(GROUP_NAME, "gfxHeightCustomAnimationSet" + as.name, s);
		customAnimationSetsCache = null;
	}

	private List<AnimationSet> customAnimationSetsCache = null;
	public List<AnimationSet> getCustomAnimationSets()
	{
		if (customAnimationSetsCache == null) {
			List<AnimationSet> l = new ArrayList<>();
			String prefix = GROUP_NAME + ".customAnimationSet";
			for (String configurationKey : configManager.getConfigurationKeys(prefix)) {
				String name = configurationKey.substring((prefix).length());
				l.add(getCustomAnimationSet(name));
			}
			customAnimationSetsCache = Collections.unmodifiableList(l);
		}
		return customAnimationSetsCache;
	}

	public void changeCustomAnimationSet(String originalName, AnimationSet newAnimationSet)
	{
		for (TransmogSet transmogSet : transmogSets) {
			for (Swap swap : transmogSet.getSwaps()) {
				for (AnimationReplacement animationReplacement : swap.animationReplacements) {
					if (
						animationReplacement.animationSet != null &&
						animationReplacement.animationSet.custom &&
						animationReplacement.animationSet.name.equals(originalName)
					) {
						animationReplacement.animationSet = newAnimationSet;
					}
				}
			}
		}
		saveCustomAnimationSet(newAnimationSet);
		saveTransmogSets();
	}

	public void deleteCustomAnimationSetUserFacing(String name)
	{
		int count = 0;
		outer:
		for (TransmogSet transmogSet : transmogSets) {
			for (Swap swap : transmogSet.getSwaps()) {
				for (AnimationReplacement ar : swap.animationReplacements) {
					if (
						ar.animationSet != null &&
						ar.animationSet.custom &&
						ar.animationSet.name.equals(name)
					) {
						count++;
						if (count > 1) {
							int result = JOptionPane.showConfirmDialog(pluginPanel,
								"You are about to delete " + count + " animation replacements that use this custom animation set. Continue?",
								"Delete " + count + " animation replacements?",
								JOptionPane.OK_CANCEL_OPTION);
							if (result == JOptionPane.CANCEL_OPTION) {
								return;
							} else {
								break outer;
							}
						}
					}
				}
			}
		}
		deleteCustomAnimationSet(name);
	}

	private void deleteCustomAnimationSet(String name)
	{
		for (TransmogSet transmogSet : transmogSets) {
			for (Swap swap : transmogSet.getSwaps()) {
				swap.animationReplacements.removeIf(ar ->
					ar.animationSet != null &&
					ar.animationSet.custom &&
					ar.animationSet.name.equals(name));
			}
		}
		configManager.unsetConfiguration(GROUP_NAME, "customAnimationSet" + name);
		configManager.unsetConfiguration(GROUP_NAME, "gfxCustomAnimationSet" + name);
		configManager.unsetConfiguration(GROUP_NAME, "gfxHeightCustomAnimationSet" + name);
		saveTransmogSets();
		clientThread.invoke(this::handleTransmogSetChange);

		pluginPanel.currentAsSwap = null;
		pluginPanel.currentAsIndex = -1;
		customAnimationSetsCache = null;
		pluginPanel.rebuild();
	}

	@RequiredArgsConstructor
	public static final class PlayerData {
		final Player player;
		long partyMemberId = -1; // only not -1 when this playerdata comes from a party.
		@Getter
		List<TransmogSet> transmogSets = null;
		/**
		 * This is updated earlier than the player's equipment inventory. It uses the kit data, so it will have some negative numbers in it if there is no gear in that slot, or it is a jaw/hair/arms or something like that.
		 */
		List<Integer> equippedItemsFromKit = new ArrayList<>();
		final List<Integer> naturalPlayerPoseAnimations = new ArrayList<>();
		AnimationReplacements currentAnimations = new AnimationReplacements();
		List<ProjectileSwap> projectileSwaps = Collections.emptyList();
		GraphicEffect currentScytheGraphicEffect = null;
		LocalPoint scytheGraphicPoint;
		int scytheModel;
		int scytheSwingCountdown = -1;
		int scytheGraphicTick = -1;
		int scytheGraphic;
		int lastRealAnimation = -1;
		boolean animationChangedThisTick = false;

		int[] currentActualState;
		int transmogHash = 0;

		int baseArmsKit = -1;
		int baseHairKit = -1;
		int baseJawKit = -1;

		public void update(PartyMemberData data)
		{
			this.transmogSets = data.transmogSets;
			this.baseArmsKit = data.baseArmsKit;
			this.baseHairKit = data.baseHairKit;
			this.baseArmsKit = data.baseArmsKit;
		}
	}

	Map<Player, PlayerData> playerData = new HashMap<>();
	@Subscribe public void onPlayerSpawned(PlayerSpawned e) {
		Player p = e.getPlayer();

		PartyMemberData pmd = partyInterface.getData(p.getName());
		if (
			(pmd != null && pmd.playerName != null && pmd.transmogSets != null) ||
			isLocalPlayer(p)
		) {
//			System.out.println("player spawn " + p.getName() + " valid data");
			createPlayerData(p, pmd);
		} else if (pmd != null) {
//			System.out.println("player spawn " + p.getName() + " name " + pmd.playerName + " transmogsets " + pmd.transmogSets);
		}
	}

	private boolean isLocalPlayer(Player p) {
		return p.getId() == client.getLocalPlayer().getId();
	}

	public PlayerData createPlayerData(Player p, PartyMemberData pmd) {
		if (playerData.containsKey(p)) return playerData.get(p);

		PlayerData data = new PlayerData(p);
		if (isLocalPlayer(p)) {
			Integer baseArmsKit = configManager.getRSProfileConfiguration(GROUP_NAME, "baseArmsKit", Integer.class);
			data.baseArmsKit = baseArmsKit != null ? baseArmsKit : -1;
			Integer baseHairKit = configManager.getRSProfileConfiguration(GROUP_NAME, "baseHairKit", Integer.class);
			data.baseHairKit = baseHairKit != null ? baseHairKit : -1;
			Integer baseJawKit = configManager.getRSProfileConfiguration(GROUP_NAME, "baseJawKit", Integer.class);
			data.baseJawKit = baseJawKit != null ? baseJawKit : -1;
			data.transmogSets = transmogSets;
		} else if (pmd != null) {
			data.partyMemberId = pmd.memberId;
			data.baseArmsKit = pmd.baseArmsKit;
			data.baseHairKit = pmd.baseHairKit;
			data.baseJawKit = pmd.baseJawKit;
			data.transmogSets = pmd.transmogSets;
		} else {
			return null;
		}
		playerData.put(p, data);
		onPlayerChanged(new PlayerChanged(p));
		return data;
	}

	@Subscribe public void onPlayerDespawned(PlayerDespawned e) {
		playerData.remove(e.getPlayer());
	}

	public PlayerData getData(Player p) {
		return playerData.get(p);
	}

	public PlayerData getData(Actor a) {
		if (!(a instanceof Player)) return null;
		return getData((Player) a);
	}

	public List<PlayerData> getData(String playerName) {
		List<PlayerData> result = new ArrayList<>();
		for (PlayerData data : playerData.values())
		{
			if (data.player.getName().equals(playerName)) {
				result.add(data);
			}
		}
		return result;
	}

	public PlayerData getLocalData() {
		return playerData.get(client.getLocalPlayer());
	}

	@Subscribe
	public void onProfileChanged(ProfileChanged e) {
		chatboxPanelManager.close();
		clientThread.invokeLater(() -> {
			reloadTransmogSetsFromConfig();
			handleTransmogSetChange();
			if (pluginPanel != null) SwingUtilities.invokeLater(pluginPanel::rebuild);
		});
		customAnimationSetsCache = null;
	}

	private void reloadTransmogSetsFromConfig()
	{
		migrate();

		try
		{
			transmogSets = getTransmogSetsFromConfig();
		}
		catch (JsonParseException | IllegalStateException ex)
		{
			log.error("issue parsing json: " + configManager.getConfiguration(GROUP_NAME, TRANSMOG_SET_KEY), ex);
			transmogSets = new ArrayList<>();
		}
	}

    @Provides
	public WeaponAnimationReplacerConfig provideConfig(ConfigManager configManager) {
		return configManager.getConfig(WeaponAnimationReplacerConfig.class);
	}

    static final Map<String, String> renames = new HashMap<>();
	static {
		renames.put("Godsword", "Godsword (Armadyl)");
		renames.put("unarmed", "Unarmed");
		renames.put("shortsword/scim/saeldor", "Dragon longsword/Saeldor");
		renames.put("staff2/wand", "Staff2/Wand");
		renames.put("Knife", "Knife (non-dragon)");
	}

	public List<TransmogSet> getTransmogSetsFromConfig() {
        String configuration = configManager.getConfiguration(GROUP_NAME, TRANSMOG_SET_KEY);
        if (configuration == null) return getDefaultTransmogSets();
		if (configuration.startsWith("NOT_JSON")) {
			configuration = configuration.substring("NOT_JSON".length());
		}
		List<TransmogSet> transmogSets = getGson().fromJson(configuration, new TypeToken<ArrayList<TransmogSet>>() {}.getType());
		if (transmogSets == null) transmogSets = new ArrayList<>();
		populateCustomAnimationSets(transmogSets, getCustomAnimationSets());
		return transmogSets;
    }

	public void populateCustomAnimationSets(List<TransmogSet> transmogSets, List<AnimationSet> customAnimationSets)
	{
		for (TransmogSet transmogSet : transmogSets)
		{
			for (Swap swap : transmogSet.getSwaps())
			{
				for (AnimationReplacement animationReplacement : swap.animationReplacements)
				{
					if (animationReplacement.animationSet != null && animationReplacement.animationSet.custom) {
						for (AnimationSet customAnimationSet : customAnimationSets)
						{
							if (customAnimationSet.name.equals(animationReplacement.animationSet.name)) {
								animationReplacement.animationSet = customAnimationSet;
							}
						}
					}
				}
			}
		}
	}

	public void saveTransmogSets() {
		if (transmogSets == null) return; // not sure how this could happen, but I've had people report it and I don't want to write null into the config.

    	// Runelite won't store config values that are valid json with a nested depth of 8 or higher. Adding "NOT_JSON"
		// makes the string not be valid json, circumventing this.
		// This might not be necessary anymore but I don't feel like updating it; it works fine as is.
        String s = "NOT_JSON" + getGson().toJson(transmogSets);
        configManager.setConfiguration(GROUP_NAME, TRANSMOG_SET_KEY, s);
    }

	/**
	 * Saves transmog sets to config, reapplies transmog and pose animations.
	 */
	public void handleTransmogSetChange() {
		saveTransmogSets();

		if (client.getLocalPlayer() != null) {
			List<PlayerData> pds = getData(client.getLocalPlayer().getName());
			for (PlayerData pd : pds)
			{
				updateTransmogAndAnimations(pd);
				updateSoundSwaps();
			}
		}

		pluginPanel.updatePartyButton();
	}

	public void updateTransmogAndAnimations(PlayerData data) {
		transmogManager.changeTransmog(data);
		updateAnimations(data);
    }

    public void deleteTransmogSet(int index) {
		transmogSets.remove(index);
		handleTransmogSetChange();
		SwingUtilities.invokeLater(pluginPanel::rebuild);
	}

    public void addNewTransmogSet(int index) {
        transmogSets.add(index, TransmogSet.createTemplate());
        saveTransmogSets();
		SwingUtilities.invokeLater(pluginPanel::rebuild);
	}

    public void moveTransmogSet(int index, boolean up) {
        if ((!up && index == transmogSets.size() - 1) || (up && index == 0)) return;
        TransmogSet swap = transmogSets.remove(index);
        transmogSets.add(index + (up ? -1 : 1), swap);
        handleTransmogSetChange();
        SwingUtilities.invokeLater(pluginPanel::rebuild);
    }

    private List<TransmogSet> getDefaultTransmogSets() {
        String configuration = "[{\"name\":\"Monkey run\",\"enabled\":false,\"minimized\":false,\"swaps\":[{\"itemRestrictions\":[-1],\"modelSwaps\":[-1],\"animationReplacements\":[{\"animationSet\":\"Cursed banana\",\"animationtypeToReplace\":\"ALL\"}],\"graphicEffects\":[]}]},{\"name\":\"Elder Maul Scythe\",\"enabled\":false,\"minimized\":false,\"swaps\":[{\"itemRestrictions\":[22324,4151,12006,4587,24551],\"modelSwaps\":[22325],\"animationReplacements\":[{\"animationSet\":\"Elder maul\",\"animationtypeToReplace\":\"ALL\"},{\"animationSet\":\"Scythe of Vitur\",\"animationtypeToReplace\":\"ATTACK\",\"animationtypeReplacement\":{\"type\":\"ATTACK_SLASH\",\"id\":8056}}],\"graphicEffects\":[{\"type\":\"SCYTHE_SWING\",\"color\":{\"value\":-4030079,\"falpha\":0.0}}]}]},{\"name\":\"Shoulder Halberd\",\"enabled\":false,\"minimized\":false,\"swaps\":[{\"itemRestrictions\":[3204,23987],\"modelSwaps\":[-1],\"animationReplacements\":[{\"animationSet\":\"Dharok's greataxe\",\"animationtypeToReplace\":\"STAND_PLUS_MOVEMENT\"}],\"graphicEffects\":[]}]},{\"name\":\"Saeldor Slash\",\"enabled\":false,\"minimized\":false,\"swaps\":[{\"itemRestrictions\":[24551,23995,23997],\"modelSwaps\":[-1],\"animationReplacements\":[{\"animationSet\":\"Inquisitor's mace\",\"animationtypeToReplace\":\"ATTACK_SLASH\",\"animationtypeReplacement\":{\"type\":\"ATTACK_CRUSH\",\"id\":4503}}],\"graphicEffects\":[]}]},{\"name\":\"Rich voider\",\"enabled\":false,\"minimized\":false,\"swaps\":[{\"itemRestrictions\":[8839,8840,8842,11664,13072,13073],\"modelSwaps\":[11826,11828,11830,7462,13237,22249,21898],\"animationReplacements\":[],\"graphicEffects\":[]}]}]";
        return getGson().fromJson(configuration, new TypeToken<ArrayList<TransmogSet>>() {}.getType());
    }

	private void swapPlayerAnimation(PlayerData data)
	{
		Player player = data.player;
		int playerAnimation = player.getAnimation();
		if (playerAnimation == -1) return;

		Optional<AnimationType> type = Constants.animationSets.stream()
			.map(set -> set.getType(playerAnimation))
			.filter(t -> t != null)
			.findFirst();
		if (!type.isPresent()) return;

		Integer replacementAnim = data.currentAnimations.getAnimation(type.get());
		if (replacementAnim != null)
		{
			log.debug("replacing animation {} with {}", playerAnimation, replacementAnim);
			player.setAnimation(replacementAnim);
			Integer gfx = data.currentAnimations.getGraphic(type.get());
			if (gfx != null && gfx != -1) { // TODO why is it null sometimes?
				Integer gfxHeight = data.currentAnimations.getGraphicHeight(type.get());
				player.setGraphic(gfx);
				player.setGraphicHeight(gfxHeight);
			}
		}

		if (data.currentScytheGraphicEffect != null && AnimationType.ATTACK.appliesTo(type.get())) {
			doScytheSwing(data);
		}
	}

	@Subscribe
	public void onSoundEffectPlayed(SoundEffectPlayed soundEffectPlayed)
	{
		int sound = soundEffectPlayed.getSoundId();
		for (SoundSwap soundSwap : soundSwaps)
		{
			if (soundSwap.toReplace == sound)
			{
				log.debug("Found sound to place, replacing with: "+soundSwap.toReplaceWith);
				clientThread.invokeLater(() -> {
					client.playSoundEffect(soundSwap.toReplaceWith);
				});
				soundEffectPlayed.consume();
				return;
			}
		}
	}

	@Subscribe
	public void onAreaSoundEffectPlayed(AreaSoundEffectPlayed soundEffectPlayed) {
//		System.out.println("areasoundeffect " + soundEffectPlayed + " " + (soundEffectPlayed.getSource() != null ? soundEffectPlayed.getSource().getName() : "nnnull"));
		int sound = soundEffectPlayed.getSoundId();
		for (SoundSwap soundSwap : soundSwaps)
		{
			if (soundSwap.toReplace == sound)
			{
				log.debug("Found area sound to place, replacing with: "+soundSwap.toReplaceWith);
				clientThread.invokeLater(() -> {
					client.playSoundEffect(soundSwap.toReplaceWith, soundEffectPlayed.getSceneX(), soundEffectPlayed.getSceneY(), soundEffectPlayed.getRange(), soundEffectPlayed.getDelay());
				});
				soundEffectPlayed.consume();
				return;
			}
		}
	}

	@Subscribe
	public void onClientTick(ClientTick event)
	{
		for (PlayerData data : playerData.values())
		{
			if (data.scytheSwingCountdown == 0) {
				createScytheSwing(data);
			} else {
				data.scytheSwingCountdown--;
			}
		}
    }

	private void replaceNoProjectileAttack(PlayerData data)
	{
		Player player = data.player;
		final WorldPoint playerPos = player.getWorldLocation();
		if (playerPos == null) return;
		final LocalPoint playerPosLocal = LocalPoint.fromWorld(client, playerPos);
		if (playerPosLocal == null) return;
		Actor target = player.getInteracting();

		for (ProjectileSwap projectileSwap : data.projectileSwaps)
		{
			ProjectileCast toReplace = projectileSwap.getToReplace();
			if (toReplace.getCastAnimation() != data.lastRealAnimation || toReplace.getProjectileId() != -1) {
				continue;
			}
			if (target == null && (toReplace.projectileId != -1 || toReplace.hitGfx != -1)) continue;

			if (toReplace.getCastGfx() != -1) {
				if (toReplace.getCastGfx() != player.getGraphic()) continue;
			} else {
				// TODO check autocast and last cast spell.
			}

			boolean isBarrage = false;
			int chebyshevDistance = chebyshevDistance(player, target, isBarrage);
			// TODO splash detection.
			int projectileTravelTime = 0;
			int graphicDelay;
			ProjectileCast toReplaceWith = projectileSwap.getToReplaceWith();
			switch (toReplace.getCastAnimation()) {
				// magic spells.
				case 811:
					projectileTravelTime = 120 - toReplaceWith.getStartMovement();
					graphicDelay = 48 + 10 * chebyshevDistance;
					break;
				case 1978:
				case 1979:
					projectileTravelTime = -5 + 10 * chebyshevDistance;
					graphicDelay = 48 + 10 * chebyshevDistance;
					break;
				// arceuus spells.
				case 8972:
				case 8974:
				case 8977:
					// TODO check these values in-game.
					projectileTravelTime = 60; // 2 ticks, according to hit delay article.
					graphicDelay = 60;
					break;
			}
			int endCycle = client.getGameCycle() + toReplaceWith.getStartMovement() + projectileTravelTime;

			replaceSpell(projectileSwap, player, playerPos, target, target != null ? target.getWorldLocation() : null, endCycle);
			break;
		}
	}

	int chebyshevDistance(Player player, Actor target, boolean isBarrage)
	{
		if (target == null) return -1;
		/*
		 * see https://oldschool.runescape.wiki/w/Hit_delay
		 * "The distance is typically measured edge-to-edge in game squares, using the same edge for both entities. I.e. distance will be calculated using an NPC's closest edge to the player, and the player's furthest edge from the NPC. However, barrage spells are a notable exception in that they calculate distance from the player to an NPC's south-west tile, which causes abnormally long hit delay when attacking a large NPC from the north or east."
		 */

		LocalPoint playerLocation = player.getLocalLocation();
		LocalPoint targetLocation = target.getLocalLocation();
		int px = playerLocation.getSceneX();
		int py = playerLocation.getSceneY();
		int tx = targetLocation.getSceneX();
		int ty = targetLocation.getSceneY();

		// Special case for >1 tile sized npc with non-barrage attack.
		if (target instanceof NPC && !isBarrage) {
			NPC npc = (NPC) target;
			int targetSize = npc.getTransformedComposition().getSize();
			if (targetSize > 1) {
				// measure distance from all 4 edges.
				int nDiff = py - (ty + targetSize - 1);
				int sDiff = ty - py;
				int wDiff = tx - px;
				int eDiff = px - (tx + targetSize - 1);
				return Math.max(Math.max(nDiff, sDiff), Math.max(wDiff, eDiff));
			}
		}

		return Math.max(Math.abs(tx - px), Math.abs(ty - py));
	}

	private Set<Projectile> lastTickProjectiles = new HashSet<>();

	@Subscribe
	public void onGameTick(GameTick e) {
		Set<Projectile> thisTickProjectiles = new HashSet<>();
		Set<Projectile> newProjectiles = new HashSet<>();
		for (Projectile p : client.getProjectiles()) {
			if (!lastTickProjectiles.contains(p)) {
				newProjectiles.add(p);
			}
			thisTickProjectiles.add(p);
		}
		for (PlayerData data : playerData.values())
		{
			boolean replaced = false;
			for (Projectile p : newProjectiles) {
				replaced = handleNewProjectile(p, data);
			}

			if (data.animationChangedThisTick && !replaced) {
				replaceNoProjectileAttack(data);
			}

			data.animationChangedThisTick = false;
		}
		lastTickProjectiles = thisTickProjectiles;
	}

	private boolean handleNewProjectile(Projectile projectile, PlayerData data) {
		if (client.getGameCycle() > projectile.getStartCycle()) return false; // skip already seen projectiles.

		// This is the player's actual location which is what projectiles use as their start position. Player#getX, #getSceneX, etc., do not work here.
		Player player = data.player;
		final WorldPoint playerPos = player.getWorldLocation();
		if (playerPos == null) return false;
		final LocalPoint playerPosLocal = LocalPoint.fromWorld(client, playerPos);
		if (playerPosLocal == null) return false;

		if (projectile.getX1() != playerPosLocal.getX() || projectile.getY1() != playerPosLocal.getY()) return false;

		int lastRealAnimation = data.lastRealAnimation;
		int castAnimation = Constants.getBaseAnimationId(lastRealAnimation);// Some standard spellbook spells use a different animation depending on the equipped weapon (or lack thereof).
		if (castAnimation == -1) return false;

		ProjectileSwap match = null;
		for (ProjectileSwap projectileSwap : data.projectileSwaps)
		{
			ProjectileCast toReplace = projectileSwap.getToReplace();
			if (
				toReplace.getProjectileId() == projectile.getId() &&
				(toReplace.getCastGfx() == -1 || toReplace.getCastGfx() == player.getGraphic())
			) {
				if (toReplace.getCastAnimation() == castAnimation) {
					match = projectileSwap;
					break;
				} else if (match == null && Constants.getBaseAnimationId(toReplace.getCastAnimation()) == castAnimation) {
					match = projectileSwap;
				}
			}
		}
		if (match != null) {
			int endCycle = projectile.getEndCycle();

			replaceSpell(match, player, projectile.getSourcePoint(), projectile.getTargetActor(), projectile.getTargetPoint(), endCycle);
			projectile.setEndCycle(0);

			return true;
		}
		return false;
	}

	private void replaceSpell(
		ProjectileSwap projectileSwap,
		Player player,
		WorldPoint source,
		Actor interacting,
		WorldPoint target,
		int endCycle
	) {
		ProjectileCast toReplace = projectileSwap.getToReplace();
		ProjectileCast toReplaceWith = projectileSwap.getToReplaceWith();

		if (toReplaceWith.getProjectileId() != -1 && target != null)
		{
			int startCycle = client.getGameCycle() + toReplaceWith.getStartMovement();
			Projectile p = client.createProjectile(toReplaceWith.getProjectileId(),
				source, toReplaceWith.getStartHeight(), null,
				target, toReplaceWith.getEndHeight(), interacting,
				startCycle, endCycle,
				toReplaceWith.getSlope(),
				toReplaceWith.getStartPos());
			lastTickProjectiles.add(p); // avoid recursive replacement on the next tick.
		}

		player.setAnimation(toReplaceWith.getCastAnimation());
		player.setGraphic(toReplaceWith.getCastGfx());
		player.setGraphicHeight(toReplaceWith.getCastGfxHeight());
		player.setSpotAnimFrame(0);

		if (interacting != null) {
			if (toReplace.getHitGfx() != -1) {
				removeSpotAnim(interacting, toReplace.getHitGfx());
			}
			int hitGfx = interacting.getGraphic() == 85 ? 85 : toReplaceWith.getHitGfx();
			interacting.createSpotAnim(client.getGameCycle() + hitGfx, hitGfx, toReplaceWith.getHitGfxHeight(), endCycle - client.getGameCycle());
		}
	}

	private void removeSpotAnim(Actor a, int id) {
		for (ActorSpotAnim spotAnim : a.getSpotAnims()) {
			if (spotAnim.getId() == id) {
				a.removeSpotAnim((int) spotAnim.getHash());
				return;
			}
		}
	}

	private void doScytheSwing(PlayerData data) {
		data.scytheSwingCountdown = 20;
		setScytheData(data);
		data.scytheGraphicTick = client.getTickCount();
		msg(client.getTickCount() + " " + client.getGameCycle() + " sc: " + data.scytheGraphic + " " + data.scytheGraphicPoint);
	}

	private void setScytheData(PlayerData data) {
		WorldPoint point = data.player.getWorldLocation();
		Actor interacting = data.player.getInteracting();

		int direction = getScytheDirection(point, interacting, data);
		if (direction == 0) point = point.dy(1);
		if (direction == 1) point = point.dx(1);
		if (direction == 2) point = point.dy(-1);
		if (direction == 3) point = point.dx(-1);
		data.scytheGraphicPoint = LocalPoint.fromWorld(client.getTopLevelWorldView(), point);

		data.scytheModel = new int[]{4004, 4003, 4005, 4006}[direction];

//		chally: 1232 1233 1234 1235
		Integer weaponId = data.equippedItemsFromKit.get(KitType.WEAPON.getIndex());
		if (weaponId == ItemID.SCYTHE_OF_VITUR || weaponId == ItemID.SCYTHE_OF_VITUR_UNCHARGED) {
			data.scytheGraphic = new int[]{506, 1172, 478, 1231}[direction];
		} else if (weaponId == ItemID.SCYTHE_OF_VITUR_BL || weaponId == ItemID.SCYTHE_OF_VITUR_UNCHARGED_BL) {
			data.scytheGraphic = new int[]{1892, 1893, 1891, 1894}[direction];
		} else if (weaponId == ItemID.SCYTHE_OF_VITUR_OR || weaponId == ItemID.SCYTHE_OF_VITUR_UNCHARGED_OR) {
			data.scytheGraphic = new int[]{1896, 1897, 1895, 1898}[direction];
		} else {
			data.scytheGraphic = -1;
		}
	}

	/** 0 1 2 3 is n e s w
	 east and west swings only apply on 2 tiles per enemy.
	 for odd size enemies, this is the middle tile on the west/east
	 for even, this is the lower of the 2 middle tiles.
	 for all other positions, the game just uses a north or south swing.
	 */
	private int getScytheDirection(WorldPoint playerLocation, Actor target, PlayerData data) {
		if (target != null) {
			int playerx = playerLocation.getX(), playery = playerLocation.getY();
			int npcw = target.getWorldLocation().getX();
			int npcs = target.getWorldLocation().getY();
			int targetSize = target instanceof NPC ? ((NPC) target).getTransformedComposition().getSize() : 1;
			int npcMiddle = npcs + (targetSize - 1) / 2;
			if (playery == npcMiddle) {
				return playerx == npcw - 1 ? 1 : 3;
			}
			return playery > npcMiddle ? 2 : 0;
		} else {
			// I know this can happen if you're attacking a target dummy in varrock, probably also in the poh.
			int orientation = data.player.getOrientation();
			// 70 is just a number I felt might work nice here.
			if (orientation > 512 - 70 && orientation < 512 + 70) {
				return 3;
			} else if (orientation > 1536 - 70 && orientation < 1536 + 70) {
				return 1;
			} else if (orientation > 512 && orientation < 1536) {
				return 0;
			} else {
				return 2;
			}
		}
	}

	private void createScytheSwing(PlayerData data)
	{
		data.scytheSwingCountdown = -1;

		RuneLiteObject runeLiteObject = client.createRuneLiteObject();
		Color scytheSwingColor = data.currentScytheGraphicEffect != null ? data.currentScytheGraphicEffect.color : null;
		if (scytheSwingColor != null)
		{
			Model model = client.loadModelData(data.scytheModel)
				.cloneVertices()
				.cloneColors()
				.recolor((short) 960, JagexColor.rgbToHSL(scytheSwingColor.getRGB(), 1.0d))
				.translate(0, -85, 0)
				.light()
				;
			runeLiteObject.setModel(model);
		} else {
			runeLiteObject.setModel(client.loadModel(data.scytheModel));
		}

		runeLiteObject.setAnimation(client.loadAnimation(1204));
		runeLiteObject.setLocation(data.scytheGraphicPoint, client.getPlane());
		runeLiteObject.getAnimationController().setOnFinished(ac -> runeLiteObject.setActive(false));
		runeLiteObject.setActive(true);
	}

	@Subscribe
	public void onGraphicsObjectCreated(GraphicsObjectCreated e) {
		for (PlayerData data : playerData.values()) {
			msg(client.getTickCount() + " " + client.getGameCycle() + " go: " + e.getGraphicsObject().getId() + ":" + data.scytheGraphic + " " + e.getGraphicsObject().getLocation() + ":" + data.scytheGraphicPoint);
			if (
				data.scytheGraphic != -1 &&
				e.getGraphicsObject().getId() == data.scytheGraphic &&
				client.getTickCount() == data.scytheGraphicTick &&
				e.getGraphicsObject().getLocation().equals(data.scytheGraphicPoint)
			) {
				e.getGraphicsObject().setFinished(true);
				data.scytheGraphic = -1;
				break;
			}
		}
	}

	public void demoCast(ProjectileCast pc)
	{
		clientThread.invoke(() -> {
			Player p = client.getLocalPlayer();
			if (p == null) return;
			if (pc.projectileId != -1)
			{
				WorldPoint wl = p.getWorldLocation();
				LocalPoint ll = p.getLocalLocation();
				int targetx = ll.getX() + (int) (700 * Math.cos((-512 - p.getOrientation()) / 2048d * 2 * Math.PI));
				int targety = ll.getY() + (int) (700 * Math.sin((-512 - p.getOrientation()) / 2048d * 2 * Math.PI));
				client.createProjectile(pc.projectileId, wl, pc.startHeight, p, WorldPoint.fromLocal(client, targetx, targety, wl.getPlane()), pc.endHeight, null, client.getGameCycle() + pc.startMovement, client.getGameCycle() + pc.startMovement + 100, pc.slope, pc.startPos);
			}
			if (pc.castAnimation != -1) {
				p.setAnimation(pc.castAnimation);
				p.setAnimationFrame(0);
			}
			if (pc.castGfx != -1) {
				p.createSpotAnim("demo".hashCode(), pc.castGfx, 92, 0);
				p.setGraphic(pc.getCastGfx());
				p.setGraphicHeight(pc.getCastGfxHeight());
				p.setSpotAnimFrame(0);
			}
		});
	}

	private static final class AnimationReplacements {
		private final Map<AnimationType, Integer> replacements = new HashMap<>();
		private final Map<GfxSlots, Integer> gfxReplacements = new HashMap<>();
		private final Map<GfxSlots, Integer> gfxHeightReplacements = new HashMap<>();

		public AnimationReplacements() {
			this(Collections.emptyList());
		}

		public AnimationReplacements(List<AnimationReplacement> replacements) {
			for (int i = replacements.size() - 1; i >= 0; i--)
			{
				applyReplacement(replacements.get(i));
			}
		}

		public void applyReplacement(Swap.AnimationReplacement replacement) {
			replaceAnimations(
				replacement.animationSet,
				replacement.animationtypeToReplace,
				replacement.animationtypeReplacement
			);
		}

		private void replaceAnimations(AnimationSet animationSet, AnimationType toReplace, AnimationType replacement) {
			if (toReplace == ATTACK) {
				if (replacement != null) {
					int id = animationSet.getAnimation(replacement);
					if (id == -1) return; // shouldn't happen

					List<AnimationType> children = new ArrayList<>(ATTACK.children);
					children.add(ATTACK);

					for (AnimationType child : children) {
						replacements.put(child, id);
						if (replacement.gfx() != null) {
							gfxReplacements.put(child.gfx(), animationSet.getGraphic(replacement));
							gfxHeightReplacements.put(child.gfx(), animationSet.getGraphicHeight(replacement));
						}
					}
				} else {
					int defaultAttack = -1;
					int defaultGfx = -1;
					int defaultGfxHeight = -1;
					for (AnimationType attackAnimation : animationSet.getAttackAnimations()) {
						defaultAttack = animationSet.getAnimation(attackAnimation);
						if (defaultAttack != -1) {
							defaultGfx = animationSet.getGraphic(attackAnimation.gfx());
							defaultGfxHeight = animationSet.getGraphicHeight(attackAnimation.gfx());
							break;
						}
					}
					if (defaultAttack == -1) return; // shouldn't be possible

					List<AnimationType> children = new ArrayList<>(ATTACK.children);
					children.add(ATTACK);

					for (AnimationType child : children) {
						int id = animationSet.getAnimation(child);
						if (id == -1) {
							replacements.put(child, defaultAttack);
							GfxSlots gfx = child.gfx();
							if (gfx != null) {
								gfxReplacements.put(gfx, defaultGfx);
								gfxHeightReplacements.put(gfx, defaultGfxHeight);
							}
						}
						replacements.put(child, id);
						GfxSlots gfx = child.gfx();
						if (gfx != null) {
							gfxReplacements.put(gfx, animationSet.getGraphic(gfx));
							gfxHeightReplacements.put(gfx, animationSet.getGraphicHeight(gfx));
						}
					}
				}
			} else if (!toReplace.hasChildren()) {
				int id = animationSet.getAnimation(replacement == null ? toReplace : replacement);
				if (id != -1) {
					replacements.put(toReplace, id);
					GfxSlots gfx = toReplace.gfx();
					if (gfx != null) {
						gfxReplacements.put(gfx, animationSet.getGraphic(gfx));
					}
				}
			} else {
				for (AnimationType child : toReplace.children) {
					replaceAnimations(animationSet, child, replacement);
				}
			}
		}

		public Integer getAnimation(AnimationType type) {
			return replacements.get(type);
		}

		public Integer getGraphic(AnimationType type) {
			GfxSlots gfx = type.gfx();
			if (gfx == null) return -1;
			return gfxReplacements.get(gfx);
		}

		public Integer getGraphicHeight(AnimationType type) {
			GfxSlots gfx = type.gfx();
			if (gfx == null) return -1;
			return gfxHeightReplacements.get(type.gfx());
		}
	}

    private void updateAnimations(PlayerData data) { // TODO cache maybe based on the current gear.
		List<Swap> matchingSwaps = getApplicableSwaps(data);

		List<AnimationReplacement> replacements = matchingSwaps.stream()
			.flatMap(swap -> swap.animationReplacements.stream()
				.filter(replacement -> replacement.animationSet != null && replacement.animationtypeToReplace != null)
				.sorted()
			)
			.collect(Collectors.toList());
		data.currentAnimations = previewAnimationReplacements != null ? previewAnimationReplacements : new AnimationReplacements(replacements);
		setPlayerPoseAnimations(data);

		data.projectileSwaps = matchingSwaps.stream().flatMap(swap -> swap.getProjectileSwaps().stream()).filter(swap -> swap.getToReplace() != null && swap.getToReplaceWith() != null).collect(Collectors.toList());
		data.currentScytheGraphicEffect = matchingSwaps.stream()
			.filter(swap -> swap.getGraphicEffects().stream().anyMatch(e -> e.type == GraphicEffect.Type.SCYTHE_SWING))
			.flatMap(swap -> swap.getGraphicEffects().stream())
			.findAny().orElse(null);
    }

    private void updateSoundSwaps() {
		soundSwaps = getApplicableSwaps(getLocalData()).stream().flatMap(swap -> swap.getSoundSwaps().stream()).filter(swap -> swap.getToReplace() != -1 && swap.getToReplaceWith() != -1).collect(Collectors.toList());
	}

    public String itemDisplayName(int itemId) {
		return Constants.getName(itemId, itemManager.getItemComposition(itemId).getMembersName());
	}

	public String itemName(Integer itemId)
	{
		if (itemId == null) return "\"null\"";
		String s = (itemId == null) ? "\"null\"" : "\"" + itemManager.getItemComposition(itemId).getName() + "\"";
		if (s.equals("\"null\"")) {
			s = Integer.toString(itemId);
		}
		return s;
	}

	private void resetAllPlayers() {
		for (PlayerData data : playerData.values()) {
			resetPlayer(data);
		}
	}

	private void resetPlayer(PlayerData data) {
		data.currentAnimations.replacements.clear();
		setPlayerPoseAnimations(data);
		transmogManager.removeTransmog(data);
	}

	/**
	 * Sets the player's pose animations (idle/walk/run/etc.).
	 */
	private void setPlayerPoseAnimations(PlayerData data)
	{
		if (data.naturalPlayerPoseAnimations.isEmpty()) return;

		if (Constants.doNotReplaceIdles.contains(data.naturalPlayerPoseAnimations.get(Constants.ActorAnimation.IDLE.ordinal()))) return;

		for (Constants.ActorAnimation animation : Constants.ActorAnimation.values())
		{
			Integer animationId = data.currentAnimations.getAnimation(animation.getType());
			if (animationId == null) animationId = data.naturalPlayerPoseAnimations.get(animation.ordinal());
			animation.setAnimation(data.player, animationId);
		}
	}

	/** Keep note of the last animationchanged in case some plugin changes it (maybe even us). */
	@Subscribe(priority = -1000.0f) // I want to run late, so that plugins that need animation changes don't see my changed animation ids, since mine are cosmetic and don't give information on what the player is actually doing.
	public void onAnimationChanged(AnimationChanged e)
	{
		PlayerData data = getData(e.getActor());
		if (data == null) return;

		data.lastRealAnimation = e.getActor().getAnimation();

		if (data.lastRealAnimation != -1) data.animationChangedThisTick = true;

		swapPlayerAnimation(data);
	}

	@Subscribe
	public void onInteractingChanged(InteractingChanged e) {
		if (e.getSource() != client.getLocalPlayer()) return;
	}

	@Subscribe(priority = 1) // I need kit data to determine what the player is wearing (equipment inventory does not update fast enough to avoid flickering), so I need this information before other plugins might change it.
	public void onPlayerChanged(PlayerChanged playerChanged) {
		PlayerData data = getData(playerChanged.getPlayer());
		if (data == null) return;

		data.equippedItemsFromKit = IntStream.of(data.player.getPlayerComposition().getEquipmentIds()).map(i -> itemManager.canonicalize(i - ITEM_OFFSET)).boxed().collect(Collectors.toList());
		recordNaturalPlayerPoseAnimations(data);

		transmogManager.reapplyTransmog(data);
		updateAnimations(data);
		if (data.player == client.getLocalPlayer()) updateSoundSwaps();
	}

	private void recordNaturalPlayerPoseAnimations(PlayerData data)
	{
		data.naturalPlayerPoseAnimations.clear();
		for (Constants.ActorAnimation animation : Constants.ActorAnimation.values())
		{
			data.naturalPlayerPoseAnimations.add(animation.getAnimation(data.player));
		}
	}

	public enum SearchType {
		TRIGGER_ITEM,
		MODEL_SWAP,
		SPELL_L,
		SPELL_R,
	}

	public void doItemSearch(Consumer<SelectionResult> onItemChosen, SearchType searchType) {
		doItemSearch(onItemChosen, () -> {}, searchType);
	}

	/**
	 * Listeners should always be called on the client thread.
	 * @param onItemChosen
	 * @param onItemDeleted
	 */
	public void doItemSearch(Consumer<SelectionResult> onItemChosen, Runnable onItemDeleted, SearchType searchType) {
		doItemSearch(onItemChosen, onItemDeleted, searchType, null);
	}

	public void doItemSearch(Consumer<SelectionResult> onItemChosen, Runnable onItemDeleted, SearchType searchType, Swap swap) {
        if (client.getGameState() != GameState.LOGGED_IN)
        {
            JOptionPane.showMessageDialog(pluginPanel,
                    "This plugin uses the in-game item search panel; you must be logged in to use this.",
                    "Log in to choose items",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }

        chatboxPanelManager.close();
        // invokelater is necessary because the close call above calls invokelater internally, and we want to run after that.
        clientThread.invokeLater(() -> {
			itemSearch.tooltipText("select");
			itemSearch.onItemSelected(onItemChosen);
			itemSearch.onItemDeleted(onItemDeleted);
			itemSearch.setType(searchType);
			itemSearch.onItemMouseOvered(
				searchType == MODEL_SWAP ?
					itemId -> setPreviewItem(itemId, swap != null && (swap.animationReplacements.isEmpty() || swap.animationReplacements.size() == 1 && swap.animationReplacements.get(0).auto != -1)) :
				searchType == SPELL_R ?
					spellId -> {if (spellId != -1) demoCast(Constants.projectilesById[spellId]);} :
					null
			);
			itemSearch.build();
			clientUI.requestFocus();
		});
	}

	private void setPreviewItem(Integer itemId, boolean previewAnimations)
	{
		previewItem = itemId;

		if (client.getLocalPlayer() == null) return;

		transmogManager.changeTransmog(getLocalData());

		AnimationSet animationSet = Constants.getAnimationSet(itemId);
		previewAnimationReplacements = animationSet == null || !previewAnimations ? null : new AnimationReplacements(Collections.singletonList(new AnimationReplacement(animationSet, ALL)));
		updateAnimations(getData(client.getLocalPlayer()));
	}

	public AsyncBufferedImage getItemImage(int itemId) {
        return itemManager.getImage(itemId);
    }

	public BufferedImage getSpellImage(ProjectileCast projectileCast)
	{
		return projectileCast.getSpriteIdIcon() != -1 ?
			spriteManager.getSprite(projectileCast.getSpriteIdIcon(), 0) :
			itemManager.getImage(projectileCast.getItemIdIcon(), 1000, false)
			;
	}

    @Subscribe
    public void onGameStateChanged(GameStateChanged event)
    {
        if (event.getGameState() == GameState.LOGIN_SCREEN) {
			if (transmogSets != null) { // Can be null during plugin startup.
				showSidePanel(!config.hideSidePanel());
			}
			lastTickProjectiles.clear(); // avoid potential memory leak.
			playerData.clear();
		} else if (event.getGameState() == GameState.LOGGED_IN) {
        	// This is necessary for transmog to show up on teleports.
			if (client.getLocalPlayer() == null) return; // happens during dcs?
        	if (client.getLocalPlayer().getPlayerComposition() != null) transmogManager.changeTransmog(getLocalData());
		}
	}

	public void demoAnimation(AnimationSet animationSet, AnimationType animationType) {
		Player player = client.getLocalPlayer();
		if (player != null)
		{
			player.setAnimation(animationSet.getAnimation(animationType));
			player.setAnimationFrame(0);
			Integer gfx = animationSet.getGraphic(animationType);
			if (gfx != null && gfx != -1) {
				Integer gfxHeight = animationSet.getGraphicHeight(animationType);
				player.setGraphic(gfx);
				player.setGraphicHeight(gfxHeight);
			}
			PlayerData data = getData(client.getLocalPlayer());
			if (data.currentScytheGraphicEffect != null) doScytheSwing(data);
		}
    }

	public Integer getWikiScrapeSlot(int itemId) {
		ItemStats itemStats = itemManager.getItemStats(itemId);
		if (itemStats == null) return null;
		ItemEquipmentStats equipment = itemStats.getEquipment();
		if (equipment == null) return null;
		return equipment.getSlot();
	}

	public Integer[] getApplicableModelSwaps(PlayerData data)
	{
		Integer[] genericTransmog = new Integer[KitType.values().length];
		Integer[] specificTransmog = new Integer[KitType.values().length];

		for (Swap swap : getApplicableSwaps(data))
		{
			Integer[] transmogMap = swap.appliesSpecificallyToGear(data.equippedItemsFromKit, this) ? specificTransmog : genericTransmog;
			for (Integer modelSwap : swap.getModelSwaps())
			{
				SlotAndKitId slotForItem = getSlotAndKitForItem(modelSwap, swap);
				if (slotForItem != null && transmogMap[slotForItem.slot] == null) {
					transmogMap[slotForItem.slot] = slotForItem.kitId;
				}
			}
		}

		for (int i = 0; i < specificTransmog.length; i++)
		{
			if (specificTransmog[i] != null)
			{
				genericTransmog[i] = specificTransmog[i];
			}
		}

		if (previewItem != -1) {
			SlotAndKitId slotForItem = getSlotAndKitForItem(previewItem, null);
			if (slotForItem != null) {
				genericTransmog[slotForItem.slot] = slotForItem.kitId;
			}
		}

		return genericTransmog;
	}

	private List<Swap> getApplicableSwaps(PlayerData data)
	{
		return data.transmogSets.stream()
			.filter(TransmogSet::isEnabled)
			.flatMap(set -> set.getSwaps().stream())
			.filter(swap -> swap.appliesToGear(data.equippedItemsFromKit, this))
			.collect(Collectors.toList());
	}

	@Value
	public static class SlotAndKitId {
		int slot;
		int kitId;
	}

	public Integer getMySlot(int modelSwap)
	{
		if (modelSwap < 0) {
			Constants.NegativeId negativeId = mapNegativeId(modelSwap);
			if (negativeId.type == HIDE_SLOT || negativeId.type == SHOW_SLOT) {
				return negativeId.id;
			}
			else
			{
				return null;
			}
		}
		else
		{
			return getSlotForNonNegativeModelId(modelSwap);
		}
	}

	public Integer getSlotForNonNegativeModelId(int modelSwap)
	{
		Integer slot = Constants.SLOT_OVERRIDES.get(modelSwap);
		// if the slot is -1, use the wiki slot to prevent messing up people's transmogs if they added the item prior to me making it -1.
		if (slot != null && slot != -1) {
			return slot;
		}

		ItemStats itemStats = itemManager.getItemStats(modelSwap);
		if (itemStats == null || itemStats.getEquipment() == null) return null;
		return itemStats.getEquipment().getSlot();
	}

	public SlotAndKitId getSlotAndKitForItem(int modelSwap, Swap swap)
	{
		if (modelSwap < 0) {
			Constants.NegativeId negativeId = mapNegativeId(modelSwap);
			if (negativeId.type == HIDE_SLOT) {
				return new SlotAndKitId(negativeId.id, 0);
			} else if (negativeId.type == SHOW_SLOT) {
				return new SlotAndKitId(negativeId.id, TransmogrificationManager.SHOW_SLOT);
			} else {
				return null;
			}
		}

		int slotOverride = swap != null ? swap.getSlotOverride(modelSwap) : -1;
		if (slotOverride == -1) {
			Integer slot = getSlotForNonNegativeModelId(modelSwap);
			slotOverride = slot != null ? slot : WEAPON_SLOT;
		}
		return new SlotAndKitId(slotOverride, modelSwap);
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged e) {
		if (e.getGroup().equals(GROUP_NAME)) {
			if (e.getKey().equals("hideSidePanel")) {
				showSidePanel(!config.hideSidePanel());
			} else if (e.getKey().equals("partyShare")) {
				if (config.partyShare()) {
					partyInterface.startUp();
					eventBus.register(partyInterface);
				} else {
					eventBus.unregister(partyInterface);
					partyInterface.shutDown();
				}
			}
		}
	}

	private void showSidePanel(boolean showSidePanel)
	{
		SwingUtilities.invokeLater(() -> {
			if (showSidePanel) {
				if (navigationButton != null) return;

				pluginPanel = new WeaponAnimationReplacerPluginPanel(this);
				pluginPanel.rebuild();

				final BufferedImage icon = ImageUtil.loadImageResource(WeaponAnimationReplacerPlugin.class, "panel_icon.png");

				navigationButton = NavigationButton.builder()
					.tooltip("Weapon Animation Replacer")
					.icon(icon)
					.priority(5)
					.panel(pluginPanel)
					.build();

				clientToolbar.addNavigation(navigationButton);
			} else {
				if (navigationButton == null) return;

				clientToolbar.removeNavigation(navigationButton);
				navigationButton = null;
				pluginPanel = null;
			}
		});
	}

	@Subscribe
	public void onCommandExecuted(CommandExecuted e) {
		if (e.getCommand().equals("warpmsg")) {
			msg = !msg;
			client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "weapon animation replacer messages " + (msg ? "on" : "off"), "");
		}
		if (e.getCommand().equals("update")) {
			partyInterface.sendTransmog();
		}
	}

	boolean msg = false;
	private void msg(String s) {
		if (msg) client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", s, "");
	}

	private TransmogSetPanel.ProjectileIdsFrame frame;
	public void registerProjectileIdsFrame(TransmogSetPanel.ProjectileIdsFrame projectileIdsFrame)
	{
		frame = projectileIdsFrame;
	}
}
