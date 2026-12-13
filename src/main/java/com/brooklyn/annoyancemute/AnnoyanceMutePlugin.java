/*
 * Copyright (c) 2020, Brooklyn <https://github.com/Broooklyn>
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 *    list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND
 * ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.brooklyn.annoyancemute;

import com.brooklyn.annoyancemute.soundeffects.AnimationSoundEffect;
import com.brooklyn.annoyancemute.soundeffects.AmbientSoundEffect;
import com.brooklyn.annoyancemute.soundeffects.SoundEffect;
import com.brooklyn.annoyancemute.soundeffects.GenericSoundEffect;
import com.brooklyn.annoyancemute.soundeffects.OtherPlayersSoundEffect;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.ImmutableSet;
import com.google.gson.Gson;
import com.google.inject.Provides;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import javax.inject.Inject;
import lombok.AccessLevel;
import lombok.Getter;
import net.runelite.api.Actor;
import net.runelite.api.AmbientSoundComposition;
import net.runelite.api.Client;
import net.runelite.api.Deque;
import net.runelite.api.GameState;
import net.runelite.api.MidiRequest;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.RandomSound;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.AmbientSoundChanged;
import net.runelite.api.events.AmbientSoundEffectCreated;
import net.runelite.api.events.GameObjectSpawned;
import net.runelite.api.gameval.AmbientSoundID;
import net.runelite.api.gameval.AnimationID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.api.events.AreaSoundEffectPlayed;
import net.runelite.api.events.ClientTick;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.SoundEffectPlayed;
import static net.runelite.api.gameval.AnimationID.DREAM_PLAYER_HUMIDIFY_SPELL;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.util.Text;

@PluginDescriptor(
	name = "Annoyance Mute",
	description = "Selectively mute annoying game sounds",
	tags = {"sound", "volume", "mute", "hub", "brooklyn", "pet", "stomp"}
)
public class AnnoyanceMutePlugin extends Plugin
{
	private static final int[] FLETCHING_SOUNDS = {
		SoundEffectID.FLETCHING_CUT,
		SoundEffectID.AMETHYST_FLETCHING,
		SoundEffectID.STRING_BOW_PLUCK_STRING,
		SoundEffectID.STRING_BOW_PULL_STRING,
		SoundEffectID.STRING_BOW_TENSION_STRING,
		SoundEffectID.STRING_BOW_TIE_STRING
	};

	// Animations that play when a player teleports
	private static final int NORMAL_TELEPORT_ANIMATION = 714;
	private static final int LUNAR_TELEPORT_ANIMATION = 1816;
	private static final int SCROLL_TELEPORT_ANIMATION = 3864;
	private static final int XERIC_TELEPORT_ANIMATION = 3865;
	private static final int WILDERNESS_TELEPORT_ANIMATION = 3867;
	private static final int CABBAGE_TELEPORT_ANIMATION = 3869;
	private static final int ARDOUGNE_TELEPORT_ANIMATION = 3872;
	private static final int BURGH_TELEPORT_ANIMATION = 3874;

	// not sure what VFX is but the first one is for sure right
	private static final int ROYAL_TITANS_TELEPORT_ANIMATION1 = AnimationID.HUMAN_TELEPORT_GIANTSOUL_AMULET_01;
	private static final int ROYAL_TITANS_TELEPORT_ANIMATION2 = AnimationID.VFX_HUMAN_TELEPORT_GIANTSOUL_AMULET_01;

	private static final int[] TELEPORT_ANIMATIONS = {
		NORMAL_TELEPORT_ANIMATION,
		LUNAR_TELEPORT_ANIMATION,
		SCROLL_TELEPORT_ANIMATION,
		XERIC_TELEPORT_ANIMATION,
		WILDERNESS_TELEPORT_ANIMATION,
		CABBAGE_TELEPORT_ANIMATION,
		ARDOUGNE_TELEPORT_ANIMATION,
		BURGH_TELEPORT_ANIMATION,
		ROYAL_TITANS_TELEPORT_ANIMATION1,
		ROYAL_TITANS_TELEPORT_ANIMATION2,
	};

	private static final String CONFIG_GROUP = "annoyancemute";
	private static final String LEGACY_REGIONAL_KEY = "ambientSoundsToMuteRegional";

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private AnnoyanceMuteConfig config;

	@Inject
	private ConfigManager configManager;

	@Inject
	private Gson gson;

	// Built from the injected gson the first time a name is needed
	private SoundNames soundNames;

	@VisibleForTesting
	public HashSet<SoundEffect> soundEffects = new HashSet<>();

	// The same effects as soundEffects, grouped by sound id so a sound can be checked with one lookup
	private Map<Integer, List<SoundEffect>> soundEffectsById = new HashMap<>();

	// Whether every sound made by a follower (a pet) is muted, cached from the config on each change
	private boolean mutePetFollowers;

	// Object ids that only spawn inside a player owned house
	private static final Set<Integer> POH_PET_HOUSE_OBJECTS = ImmutableSet.of(
		ObjectID.POH_MENAGERIE_PETHOUSE_HOTSPOT,
		ObjectID.POH_MENAGERIE_PETHOUSE_1,
		ObjectID.POH_MENAGERIE_PETHOUSE_2,
		ObjectID.POH_MENAGERIE_PETHOUSE_3,
		ObjectID.POH_MENAGERIE_PETHOUSE_4,
		ObjectID.POH_MENAGERIE_PETHOUSE_5,
		ObjectID.POH_MENAGERIE_PETHOUSE_6
	);

	// Set once a pet house object spawns, reset when a new scene starts loading
	private boolean isInPoh;

	// The user's custom "sounds to mute" list, parsed once per config change
	private Set<Integer> selectedSounds = Collections.emptySet();

	@Getter(AccessLevel.PUBLIC)
	public HashSet<SoundEffect> ambientSoundsToMute = new HashSet<>();

	// The same effects as ambientSoundsToMute, grouped by sound id
	private Map<Integer, List<AmbientSoundEffect>> ambientSoundsToMuteById = new HashMap<>();

	// Ids (AmbientSoundID) of the location based ambient sounds, set by the server, that get muted whole
	private Set<Integer> newAmbientSoundsToMute = new HashSet<>();

	private final List<net.runelite.api.AmbientSoundEffect> soundsToKeep = new ArrayList<>();

	// What the server set ambient sound looked like before "Muted Sounds" ids were taken out of it
	private final Map<RandomSound, int[]> originalRandomSoundIds = new IdentityHashMap<>();
	private final Map<List<RandomSound>, List<RandomSound>> originalRandomSoundLists = new IdentityHashMap<>();

	int currentPlayerRegionId = -1;

	// Jingle (midi archive) ids that play when entering a player owned house, one per house style.
	// There are no gamevals for jingles
	private static final Set<Integer> POH_ENTRANCE_JINGLES = ImmutableSet.of(
		16,  // Tropical Wood
		18,  // Whitewashed Stone
		19,  // Fremennik-Style Wood
		20,  // Basic Wood, Twisted theme
		21,  // Basic Stone
		22,  // Fancy Stone
		112, // Deathly Mansion, Wilderness theme
		279, // Hosidius
		286, // Festive (Cosy cabin theme)
		307, // Canifis
		308  // Civitas
	);

	// Music volume to restore on the next client tick after muting a house jingle, -1 when nothing is muted
	private int pohJingleRestoreVolume = -1;
	private boolean pohJingleWasPlaying;

	@Provides
	AnnoyanceMuteConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(AnnoyanceMuteConfig.class);
	}

	@Override
	public void startUp()
	{
		migrate();
		setUpMutes();
		reloadScene();
	}

	@Override
	public void shutDown()
	{
		isInPoh = false;
		soundEffects.clear();
		soundEffectsById.clear();
		pohJingleWasPlaying = false;
		clientThread.invoke(this::restoreAmbientSoundRandomSounds);
		clientThread.invoke(this::restorePohJingleVolume);
		reloadScene();
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged configChanged)
	{
		if (configChanged.getGroup().equals("annoyancemute"))
		{
			setUpMutes();

			switch (configChanged.getKey())
			{
				case "muteMagicTrees":
				case "muteHousePortal":
				case "muteWhiteNoise":
				case "muteChirps":
				case "muteWater":
				case "muteRanges":
				case "muteFortisColosseum":
				case "muteStranglewoodHowls":
				case "ambientSoundsToMute":
				case "soundsToMute":
					reloadScene();
					break;
				default:
					if (configChanged.getKey().startsWith("muteNewAmbient"))
					{
						reloadScene();
					}
			}
		}
	}

	// Reload the scene to reapply ambient sounds
	private void reloadScene()
	{
		soundsToKeep.clear();
		clientThread.invoke(() ->
		{
			if (client.getGameState() == GameState.LOGGED_IN)
			{
				client.setGameState(GameState.LOADING);
			}
		});
	}

	@Subscribe(priority = -2) // priority -2 to run after music plugin
	public void onAmbientSoundEffectCreated(AmbientSoundEffectCreated ambientSoundEffectCreated)
	{
		WorldView worldView = ambientSoundEffectCreated.getWorldView();
		if (!worldView.isTopLevel())
			return;

		net.runelite.api.AmbientSoundEffect created = ambientSoundEffectCreated.getAmbientSoundEffect();
		removeSelectedSounds(created.getRandomSound());

		if (hasNoAmbientMutes())
			return;

		// Only take out the effect that was just created. Rebuilding the list from soundsToKeep here would drop
		// every effect created since that list was made, e.g. the ornate pool fountain when the house portal loads.
		if (shouldMuteAmbientSoundEffect(created))
		{
			removeAmbientSoundEffect(worldView.getAmbientSoundEffects(), created);
		}
	}

	// The game's deque can only be cleared and appended to, so put back everything except the removed effect
	private static void removeAmbientSoundEffect(Deque<net.runelite.api.AmbientSoundEffect> ambientSoundEffects,
		net.runelite.api.AmbientSoundEffect toRemove)
	{
		List<net.runelite.api.AmbientSoundEffect> remaining = new ArrayList<>();
		for (net.runelite.api.AmbientSoundEffect ambientSoundEffect : ambientSoundEffects)
		{
			if (ambientSoundEffect != toRemove)
			{
				remaining.add(ambientSoundEffect);
			}
		}
		ambientSoundEffects.clear();
		remaining.forEach(ambientSoundEffects::addLast);
	}

	// In some areas the server sets a single ambient sound (client.getAmbientSound()) with its own random sounds
	@Subscribe(priority = -2) // priority -2 to run after music plugin
	public void onAmbientSoundChanged(AmbientSoundChanged ambientSoundChanged)
	{
		muteAmbientSounds();
	}

	private boolean hasNoAmbientMutes()
	{
		return ambientSoundsToMute.isEmpty() && newAmbientSoundsToMute.isEmpty();
	}

	@Nullable
	private static int[] getRandomSounds(net.runelite.api.AmbientSoundEffect ambientSoundEffect)
	{
		RandomSound randomSound = ambientSoundEffect.getRandomSound();
		return randomSound == null ? null : randomSound.getSoundEffectIds();
	}

	@Subscribe(priority = -2) // priority -2 to run after music plugin
	public void onGameStateChanged(GameStateChanged gameStateChanged)
	{
		GameState gameState = gameStateChanged.getGameState();

		if (gameState == GameState.LOGIN_SCREEN)
		{
			restorePohJingleVolume();
		}

		// the scene is rebuilt on LOADING and the house objects spawn again if we are still in one
		if (gameState == GameState.LOADING)
		{
			isInPoh = false;
		}

		// on map load mute ambient sounds
		if (gameState == GameState.LOGGED_IN)
		{
			Player localPlayer = client.getLocalPlayer();
			if (localPlayer != null)
			{
				WorldPoint wp = localPlayer.getWorldLocation();
				currentPlayerRegionId = wp.getRegionID();
			}
			muteAmbientSounds();
		}
	}

	@Subscribe
	public void onGameTick(GameTick e)
	{
		// on first login and on region changes we can mute the ambient sounds that are region based
		// this function might not be necessary tbh
		Player localPlayer = client.getLocalPlayer();
		if (localPlayer != null)
		{
			WorldPoint wp = localPlayer.getWorldLocation();
			if (wp.getRegionID() != currentPlayerRegionId)
			{
				currentPlayerRegionId = wp.getRegionID();
				muteAmbientSounds();
			}
		}
	}

	@Subscribe
	public void onClientTick(ClientTick e)
	{
		boolean playing = config.mutePohJingle() && isPohJinglePlaying();

		// Volume 0 stops the jingle straight away. Restoring one client tick later lets the house music,
		// which is requested a little after the jingle starts, play as normal
		if (pohJingleRestoreVolume >= 0)
		{
			restorePohJingleVolume();
		}
		// Only when the jingle first starts, so a jingle that keeps playing never toggles the volume every tick
		else if (playing && !pohJingleWasPlaying)
		{
			mutePohJingle();
		}

		pohJingleWasPlaying = playing;
	}

	private boolean isPohJinglePlaying()
	{
		List<MidiRequest> requests = client.getActiveMidiRequests();
		if (requests == null)
		{
			return false;
		}

		for (MidiRequest request : requests)
		{
			if (request.isJingle() && POH_ENTRANCE_JINGLES.contains(request.getArchiveId()))
			{
				return true;
			}
		}
		return false;
	}

	private void mutePohJingle()
	{
		// The Basic Wood jingle also plays in a cutscene in Daddy's Home, leave that one alone
		if (client.getVarbitValue(VarbitID.CUTSCENE_STATUS) == 1)
		{
			return;
		}

		// getMusicVolume returns the music volume setting, which setMusicVolume does not change
		int volume = client.getMusicVolume();
		if (volume <= 0)
		{
			return;
		}

		pohJingleRestoreVolume = volume;
		client.setMusicVolume(0);
	}

	private void restorePohJingleVolume()
	{
		if (pohJingleRestoreVolume < 0)
		{
			return;
		}

		client.setMusicVolume(pohJingleRestoreVolume);
		pohJingleRestoreVolume = -1;
	}

	@Subscribe
	public void onGameObjectSpawned(GameObjectSpawned event)
	{
		if (isInPoh)
		{
			return;
		}

		// The pet house (menagerie) objects only exist in a player owned house
		if (POH_PET_HOUSE_OBJECTS.contains(event.getGameObject().getId()))
		{
			isInPoh = true;
		}
	}

	// Check the ambient sounds currently being played and remove the ones that should be muted. That is both the
	// ambient sound effects and the ambient sound the server set, if there is one
	private void muteAmbientSounds()
	{
		if (!hasNoAmbientMutes() || !selectedSounds.isEmpty())
		{
			muteAmbientSoundEffects();
		}

		AmbientSoundComposition ambientSound = client.getAmbientSound();
		if (ambientSound == null)
		{
			return;
		}

		// the whole ambient sound goes if it is one of the selected new (location based) ambient sounds
		if (newAmbientSoundsToMute.contains(ambientSound.getId()))
		{
			client.setAmbientSound(null);
			return;
		}

		removeSelectedSoundsFromAmbientSound(ambientSound);
	}

	private void muteAmbientSoundEffects()
	{
		soundsToKeep.clear();
		Deque<net.runelite.api.AmbientSoundEffect> ambientSoundEffects = client.getTopLevelWorldView().getAmbientSoundEffects();

		for (net.runelite.api.AmbientSoundEffect ambientSoundEffect : ambientSoundEffects)
		{
			if (!shouldMuteAmbientSoundEffect(ambientSoundEffect))
			{
				// keep the effect, but take the "Muted Sounds" ids out of its random sounds
				removeSelectedSounds(ambientSoundEffect.getRandomSound());
				soundsToKeep.add(ambientSoundEffect);
			}
		}

		restoreSoundsToKeep();
	}

	private boolean shouldMuteAmbientSoundEffect(net.runelite.api.AmbientSoundEffect ambientSoundEffect)
	{
		int[] randomSounds = getRandomSounds(ambientSoundEffect);

		// ambient sounds with a -1 soundid with no other sounds with them can just be removed, it's probably a magic tree.
		if (config.muteMagicTrees() && ambientSoundEffect.getSoundEffectId() == -1
			&& (randomSounds == null || randomSounds.length == 0))
		{
			return true;
		}

		List<AmbientSoundEffect> mutedAmbientsSameID = ambientSoundsToMuteById
			.getOrDefault(ambientSoundEffect.getSoundEffectId(), Collections.emptyList());
		boolean muteSound = false;
		for (int i = 0; i < mutedAmbientsSameID.size() && !muteSound; i++)
		{
			int[] randomSoundsToMatch = mutedAmbientsSameID.get(i).getRandomSoundEffects();

			// mute if id is the same and there are no random sounds
			if (randomSoundsToMatch.length == 0)
			{
				muteSound = true;
			}

			// mute only if the random sounds are similar to a selection
			if (randomSounds != null && randomSoundsToMatch.length != 0 && arraysLikeEnough(randomSounds, randomSoundsToMatch))
			{
				muteSound = true;
			}

			// if ambient sound is configured with a regionid
			int regionId = mutedAmbientsSameID.get(i).getRegionId();
			if (muteSound && regionId != -1)
			{
				// if current player region is not the same location as the defined regionid, don't mute the sound
				if (currentPlayerRegionId != regionId)
				{
					muteSound = false;
					break;
				}
			}
		}
		return muteSound;
	}

	// Take the sounds listed in the "Muted Sounds" config out of the ambient sound the server set.
	// The client only accepts its own AmbientSoundComposition in setAmbientSound (it casts it), so a new
	// composition can't be made; the random sounds are edited in place and the edited composition is set again.
	private void removeSelectedSoundsFromAmbientSound(AmbientSoundComposition ambientSound)
	{
		if (selectedSounds.isEmpty())
		{
			return;
		}

		// the looping sounds can't be removed from the composition, so the whole ambient sound has to go
		if (anySelected(ambientSound.getSoundEffectIds()))
		{
			client.setAmbientSound(null);
			return;
		}

		List<RandomSound> randomSounds = ambientSound.getRandomSounds();
		if (randomSounds == null || randomSounds.isEmpty())
		{
			return;
		}

		boolean changed = false;
		List<RandomSound> emptied = new ArrayList<>();
		for (RandomSound randomSound : randomSounds)
		{
			int[] ids = randomSound.getSoundEffectIds();
			if (!anySelected(ids))
			{
				continue;
			}

			int[] remaining = Arrays.stream(ids).filter(id -> !selectedSounds.contains(id)).toArray();
			if (remaining.length == 0)
			{
				emptied.add(randomSound);
				continue;
			}
			// compositions are cached by the client, remember the original ids so they can be put back
			originalRandomSoundIds.putIfAbsent(randomSound, ids);
			randomSound.setSoundEffectIds(remaining);
			changed = true;
		}

		// a random sound with no ids left can't play anything, take it out of the composition
		if (!emptied.isEmpty())
		{
			originalRandomSoundLists.putIfAbsent(randomSounds, new ArrayList<>(randomSounds));
			randomSounds.removeAll(emptied);
			changed = true;
		}

		if (changed)
		{
			client.setAmbientSound(ambientSound);
		}
	}

	// Take the "Muted Sounds" ids out of an ambient sound effect's random sound, the looping sound keeps playing.
	// When nothing is left the ids are set to null, the client skips a null random sound but would crash on an empty one.
	private void removeSelectedSounds(@Nullable RandomSound randomSound)
	{
		if (randomSound == null || selectedSounds.isEmpty())
		{
			return;
		}

		int[] ids = randomSound.getSoundEffectIds();
		if (!anySelected(ids))
		{
			return;
		}

		int[] remaining = Arrays.stream(ids).filter(id -> !selectedSounds.contains(id)).toArray();
		// random sounds can be shared and cached by the client, remember the original ids so they can be put back
		originalRandomSoundIds.putIfAbsent(randomSound, ids);
		randomSound.setSoundEffectIds(remaining.length == 0 ? null : remaining);
	}

	private boolean anySelected(@Nullable int[] ids)
	{
		return ids != null && Arrays.stream(ids).anyMatch(id -> selectedSounds.contains(id));
	}

	// Put back the random sounds removed by removeSelectedSoundsFromAmbientSound
	private void restoreAmbientSoundRandomSounds()
	{
		originalRandomSoundIds.forEach(RandomSound::setSoundEffectIds);
		originalRandomSoundIds.clear();
		originalRandomSoundLists.forEach((list, original) ->
		{
			list.clear();
			list.addAll(original);
		});
		originalRandomSoundLists.clear();
	}

	// Clear the game's ambient sounds (mutes all of them), then add back the ones that are not black listed
	private void restoreSoundsToKeep()
	{
		Deque<net.runelite.api.AmbientSoundEffect> ambientSoundEffects = client.getTopLevelWorldView().getAmbientSoundEffects();
		ambientSoundEffects.clear();
		for (net.runelite.api.AmbientSoundEffect ambientSoundEffect : soundsToKeep)
		{
			ambientSoundEffects.addLast(ambientSoundEffect);
		}
	}

	// i can't be asked to find every single instance of 2184's ambient sound and all unique arrays
	// so let's find similar ones and include them as mutes
	private boolean arraysLikeEnough(int[] array1, int[] array2)
	{
		int total = 0;
		int totalSimilar = 0;

		for (int int1 : array1)
		{
			total++;
			for (int int2 : array2)
			{
				if (int1 == int2)
				{
					totalSimilar++;
				}
			}
		}

		return ((double) totalSimilar / total > 0.75);
	}

	@VisibleForTesting
	public void setUpMutes()
	{
		soundEffects = new HashSet<>();
		mutePetFollowers = config.mutePetSounds();

		// this
		if (config.muteREEEE())
		{
			addGeneric(SoundEffectID.ACB_REEEE);
		}
		if (config.muteCannon())
		{
			addGeneric(SoundEffectID.CANNON_SPIN, SoundEffectID.SHATTERED_CANNON_SPIN);
		}
		if (config.muteIceSpellsImpact())
		{
			addGeneric(SoundEffectID.ICE_BARRAGE_LAND, SoundEffectID.ICE_BLITZ_LAND,
				SoundEffectID.ICE_BURST_LAND, SoundEffectID.ICE_RUSH_LAND);
		}
		if (config.muteIceSpellsCast())
		{
			addGeneric(SoundEffectID.ICE_SPELL_CAST);
		}
		if (config.muteThralls())
		{
			addGeneric(SoundEffectID.WATER_STRIKE_CAST, SoundEffectID.WATER_STRIKE_LAND, SoundEffectID.ZOMBIE_THRALL_ATTACK,
				SoundEffectID.IMP_RANGED_THRALL_ATTACK_1, SoundEffectID.IMP_RANGED_THRALL_ATTACK_2,
				SoundEffectID.IMP_MAGE_THRALL_ATTACK_1, SoundEffectID.IMP_MAGE_THRALL_ATTACK_2, SoundEffectID.IMP_MAGE_THRALL_ATTACK_3,
				SoundEffectID.IMP_MELEE_THRALL_ATTACK_1, SoundEffectID.IMP_MELEE_THRALL_ATTACK_2, SoundEffectID.IMP_MELEE_THRALL_ATTACK_3);
		}

		// ------- NPCs -------
		if (config.muteCaveHorrors())
		{
			addGeneric(SoundEffectID.CAVE_HORROR);
		}
		if (config.muteCows())
		{
			addGeneric(SoundEffectID.MOO_MOO);
		}
		if (config.muteDemons())
		{
			addGeneric(SoundEffectID.GREATER_DEMON_ATTACK, SoundEffectID.GREATER_DEMON_DEATH, SoundEffectID.GREATER_DEMON_PARRY,
				SoundEffectID.DEMON_ATTACK, SoundEffectID.DEMON_DEATH, SoundEffectID.DEMON_PARRY);
		}
		if (config.muteDustDevils())
		{
			addGeneric(SoundEffectID.DUST_DEVIL_ATTACK, SoundEffectID.DUST_DEVIL_DEATH, SoundEffectID.DUST_DEVIL_PARRY);
		}
		if (config.muteWyverns())
		{
			addGeneric(SoundEffectID.FOSSIL_ISLAND_WYVERN_69, SoundEffectID.FOSSIL_ISLAND_WYVERN_71, SoundEffectID.FOSSIL_ISLAND_WYVERN_73);
		}
		if (config.muteJellies())
		{
			addGeneric(SoundEffectID.JELLY_ATTACK, SoundEffectID.JELLY_DEATH, SoundEffectID.JELLY_PARRY);
		}
		if (config.muteNailBeasts())
		{
			addGeneric(SoundEffectID.NAIL_BEAST_ATTACK, SoundEffectID.NAIL_BEAST_DEATH, SoundEffectID.NAIL_BEAST_PARRY);
		}
		if (config.muteNechryael())
		{
			addGeneric(SoundEffectID.NECHRYAEL_ATTACK, SoundEffectID.NECHRYAE_DEATH, SoundEffectID.NECHRYAEL_PARRY);
		}
		if (config.muteNightmare())
		{
			addGeneric(SoundEffectID.NIGHTMARE_SOUND);
		}

		// Applicable to both pet sounds and random event sounds
		if (config.mutePetSounds() || config.muteRandoms())
		{
			addGeneric(SoundEffectID.CAT_HISS);
		}

		if (config.muteRandoms())
		{
			addGeneric(SoundEffectID.NPC_TELEPORT_WOOSH, SoundEffectID.EVIL_BOB, SoundEffectID.DRUNKEN_DWARF, SoundEffectID.POSTIE_PETE, SoundEffectID.FROG_SPLASH);
		}
		if (config.muteScarabs())
		{
			addGeneric(SoundEffectID.SCARAB_ATTACK_SOUND, SoundEffectID.SCARAB_SPAWN_SOUND);
		}
		if (config.muteSire())
		{
			addGeneric(SoundEffectID.SIRE_SPAWNS, SoundEffectID.SIRE_SPAWNS_DEATH);
		}
		if (config.muteSpectres())
		{
			addGeneric(SoundEffectID.SPECTRE_ATTACK_SHOOT, SoundEffectID.SPECTRE_ATTACK_HIT,
				SoundEffectID.SPECTRE_DEATH, SoundEffectID.SPECTRE_PARRY);
		}
		if (config.muteTekton())
		{
			addGeneric(SoundEffectID.METEOR);
		}
		if (config.muteTownCrierSounds())
		{
			addGeneric(SoundEffectID.TOWN_CRIER_BELL_DING, SoundEffectID.TOWN_CRIER_BELL_DONG, SoundEffectID.TOWN_CRIER_SHOUT_SQUEAK);
		}

		// ------- Skilling -------
		if (config.muteAlchemy())
		{
			addGeneric(SoundEffectID.HIGH_ALCHEMY, SoundEffectID.LOW_ALCHEMY,
				SoundEffectID.TRAIL_BLAZERS_HIGH_ALCHEMY, SoundEffectID.TRAIL_BLAZERS_LOW_ALCHEMY);
		}
		if (config.muteChopChop())
		{
			addGeneric(SoundEffectID.CHOP_CHOP);
		}
		if (config.muteSmashing())
		{
			addGeneric(SoundEffectType.AREA_SOUND_EFFECT, SoundEffectID.SMASHING);
		}
		if (config.muteDenseEssence())
		{
			addGeneric(SoundEffectID.CHISEL);
		}
		if (config.muteFiremaking())
		{
			addGeneric(SoundEffectID.FIREMAKING_LOG_BURN, SoundEffectID.FIREMAKING_LOG_LIGHT);
		}
		if (config.muteFishingMode() == MuteMode.ALL)
		{
			addGeneric(SoundEffectID.FISHING_SOUND);
		}
		else if (config.muteFishingMode() == MuteMode.ONLY_OTHERS)
		{
			addOtherPlayers(SoundEffectID.FISHING_SOUND);
		}
		if (config.muteFletchingMode() == MuteMode.ALL)
		{
			addGeneric(FLETCHING_SOUNDS);
		}
		else if (config.muteFletchingMode() == MuteMode.ONLY_OTHERS)
		{
			addOtherPlayers(FLETCHING_SOUNDS);
		}
		if (config.muteHumidifyMode() == MuteMode.ALL)
		{
			addGeneric(SoundEffectID.HUMIDIFY_SOUND);
		}
		else if (config.muteHumidifyMode() == MuteMode.ONLY_OTHERS)
		{
			addAnimation(SoundEffectID.HUMIDIFY_SOUND, DREAM_PLAYER_HUMIDIFY_SPELL);
		}
		if (config.mutePickpocket())
		{
			addGeneric(SoundEffectID.PICKPOCKET_PLOP);
		}
		if (config.mutePickpocketStun())
		{
			addGeneric(SoundEffectID.PICKPOCKET_STUN);
		}
		if (config.muteMiningMode() == MuteMode.ALL)
		{
			addGeneric(SoundEffectID.MINING_PICK_SWING_1, SoundEffectID.MINING_PICK_SWING_2);
		}
		else if (config.muteMiningMode() == MuteMode.ONLY_OTHERS)
		{
			addOtherPlayers(SoundEffectID.MINING_PICK_SWING_1, SoundEffectID.MINING_PICK_SWING_2);
		}
		if (config.mutePlankMake())
		{
			addGeneric(SoundEffectID.PLANK_MAKE);
		}
		if (config.muteStringJewellery())
		{
			addGeneric(SoundEffectID.STRING_JEWELLERY);
		}
		if (config.muteWoodcuttingMode() == MuteMode.ALL)
		{
			addGeneric(SoundEffectID.WOODCUTTING_CHOP);
		}
		else if (config.muteWoodcuttingMode() == MuteMode.ONLY_OTHERS)
		{
			addOtherPlayers(SoundEffectID.WOODCUTTING_CHOP);
		}
		if (config.muteChargeOrb())
		{
			addGeneric(SoundEffectID.CHARGE_EARTH_ORB, SoundEffectID.CHARGE_AIR_ORB,
				SoundEffectID.CHARGE_FIRE_ORB, SoundEffectID.CHARGE_WATER_ORB);
		}

		// ------- Prayers -------
		if (config.muteThickSkin())
		{
			addGeneric(SoundEffectID.THICK_SKIN);
		}
		if (config.muteBurstofStrength())
		{
			addGeneric(SoundEffectID.BURST_OF_STRENGTH);
		}
		if (config.muteClarityOfThought())
		{
			addGeneric(SoundEffectID.CLARITY_OF_THOUGHT);
		}
		if (config.muteRockSkin())
		{
			addGeneric(SoundEffectID.ROCK_SKIN);
		}
		if (config.muteSuperhumanStrength())
		{
			addGeneric(SoundEffectID.SUPERHUMAN_STRENGTH);
		}
		if (config.muteImprovedReflexes())
		{
			addGeneric(SoundEffectID.IMPROVED_REFLEXES);
		}
		if (config.muteRapidHeal())
		{
			addGeneric(SoundEffectID.RAPID_HEAL);
		}
		if (config.muteProtectItem())
		{
			addGeneric(SoundEffectID.PROTECT_ITEM);
		}
		if (config.muteHawkEye())
		{
			addGeneric(SoundEffectID.HAWK_EYE);
		}
		if (config.muteMysticLore())
		{
			addGeneric(SoundEffectID.MYSTIC_LORE);
		}
		if (config.muteSteelSkin())
		{
			addGeneric(SoundEffectID.STEEL_SKIN);
		}
		if (config.muteUltimateStrength())
		{
			addGeneric(SoundEffectID.ULTIMATE_STRENGTH);
		}
		if (config.muteIncredibleReflexes())
		{
			addGeneric(SoundEffectID.INCREDIBLE_REFLEXES);
		}
		if (config.muteProtectFromMagic())
		{
			addGeneric(SoundEffectID.PROTECT_FROM_MAGIC);
		}
		if (config.muteProtectFromRange())
		{
			addGeneric(SoundEffectID.PROTECT_FROM_RANGE);
		}
		if (config.muteProtectFromMelee())
		{
			addGeneric(SoundEffectID.PROTECT_FROM_MELEE);
		}
		if (config.muteEagleEye())
		{
			addGeneric(SoundEffectID.EAGLE_EYE);
		}
		if (config.muteMysticMight())
		{
			addGeneric(SoundEffectID.MYSTIC_MIGHT);
		}
		if (config.muteRetribution())
		{
			addGeneric(SoundEffectID.RETRIBUTION);
		}
		if (config.muteRedemption())
		{
			addGeneric(SoundEffectID.REDEMPTION);
		}
		if (config.muteSmite())
		{
			addGeneric(SoundEffectID.SMITE);
		}
		if (config.mutePreserve())
		{
			addGeneric(SoundEffectID.PRESERVE);
		}
		if (config.muteChivalry())
		{
			addGeneric(SoundEffectID.CHIVALRY);
		}
		if (config.mutePiety())
		{
			addGeneric(SoundEffectID.PIETY);
		}
		if (config.muteRigour())
		{
			addGeneric(SoundEffectID.RIGOUR);
		}
		if (config.muteAugury())
		{
			addGeneric(SoundEffectID.AUGURY);
		}
		if (config.muteMysticVigour())
		{
			addGeneric(SoundEffectID.MYSTIC_VIGOUR);
		}
		if (config.muteDeadeye())
		{
			addGeneric(SoundEffectID.DEADEYE);
		}
		if (config.muteZeal())
		{
			addGeneric(SoundEffectID.ZEAL);
		}
		if (config.muteDeactivatePrayer())
		{
			addGeneric(SoundEffectID.DEACTIVATE_PRAYER);
		}

		// ------- Miscellaneous -------
		if (config.muteFishingExplosive())
		{
			addGeneric(SoundEffectID.FISHING_EXPLOSIVE);
		}
		if (config.muteHealOther())
		{
			addGeneric(SoundEffectID.HEAL_OTHER_2, SoundEffectID.HEAL_OTHER_3, SoundEffectID.HEAL_OTHER_4, SoundEffectID.HEAL_OTHER_5);
		}
		if (config.muteItemDrop())
		{
			addGeneric(SoundEffectID.ITEM_DROP);
		}
		if (config.muteLevelUp())
		{
			addGeneric(SoundEffectID.LEVEL_UP_1, SoundEffectID.LEVEL_UP_2);
		}
		if (config.muteNPCContact())
		{
			addGeneric(SoundEffectID.NPC_CONTACT);
		}
		if (config.muteSnowballSounds())
		{
			addGeneric(SoundEffectID.SNOWBALL_HIT, SoundEffectID.SNOWBALL_THROW);
		}
		if (config.muteTeleother())
		{
			addGeneric(SoundEffectID.TELEOTHER);
		}
		if (config.muteTeleportMode() == MuteMode.ALL)
		{
			addGeneric(SoundEffectID.TELEPORT_VWOOP, SoundEffectID.TWIN_GIANT_SOUL_AMULET_TELEPORT1, SoundEffectID.TWIN_GIANT_SOUL_AMULET_TELEPORT2);
		}
		else if (config.muteTeleportMode() == MuteMode.ONLY_OTHERS)
		{
			addAnimation(SoundEffectID.TELEPORT_VWOOP, TELEPORT_ANIMATIONS);
			addAnimation(SoundEffectID.TWIN_GIANT_SOUL_AMULET_TELEPORT1, TELEPORT_ANIMATIONS);
			addAnimation(SoundEffectID.TWIN_GIANT_SOUL_AMULET_TELEPORT2, TELEPORT_ANIMATIONS);
		}
		if (config.muteRubberChickenSounds())
		{
			addGeneric(SoundEffectID.WHACK);
		}
		if (config.muteObelisk())
		{
			addGeneric(SoundEffectID.WILDY_OBELISK);
		}

		// Ambient Sounds
		ambientSoundsToMute = new HashSet<>();

		if (config.muteMagicTrees())
		{
			addAmbient(SoundEffectID.MAGIC_TREE);
		}
		if (config.muteHousePortal())
		{
			addAmbient(SoundEffectID.HOUSE_PORTAL);
		}
		if (config.muteWhiteNoise())
		{
			addAmbient(SoundEffectID.COMMON_BACKGROUND_1, SoundEffectID.COMMON_BACKGROUND_2184_STATIC_1);

			addAmbient(SoundEffectID.STATIC_1, SoundEffectID.STATIC_2, SoundEffectID.STATIC_3, SoundEffectID.STATIC_4, SoundEffectID.STATIC_5);
		}
		if (config.muteChirps())
		{
			addAmbient(SoundEffectID.COMMON_BACKGROUND_1, SoundEffectID.COMMON_BACKGROUND_2184_BIRD_1);
			addAmbient(SoundEffectID.COMMON_BACKGROUND_1, SoundEffectID.COMMON_BACKGROUND_2184_BIRD_2);
			addAmbient(SoundEffectID.COMMON_BACKGROUND_1, SoundEffectID.COMMON_BACKGROUND_2184_BIRD_3);
			addAmbient(SoundEffectID.COMMON_BACKGROUND_1, SoundEffectID.COMMON_BACKGROUND_2184_BIRD_4);

			addAmbient(SoundEffectID.CRICKET_1, SoundEffectID.CRICKET_2, SoundEffectID.CRICKET_3,
				SoundEffectID.CRICKET_4, SoundEffectID.CRICKET_5, SoundEffectID.CRICKET_6);
		}
		if (config.muteWater())
		{
			addAmbient(SoundEffectID.COMMON_BACKGROUND_1, SoundEffectID.COMMON_BACKGROUND_2184_WATER_1);
			addAmbient(SoundEffectID.COMMON_BACKGROUND_1, SoundEffectID.COMMON_BACKGROUND_2184_WATER_2);

			addAmbient(SoundEffectID.WATER_1, SoundEffectID.WATER_2, SoundEffectID.WATER_3, SoundEffectID.WATER_4,
				SoundEffectID.WATER_5, SoundEffectID.WATER_6, SoundEffectID.WATER_7, SoundEffectID.WATER_8,
				SoundEffectID.WATER_9, SoundEffectID.WATER_10, SoundEffectID.WATER_11, SoundEffectID.WATER_12);
		}
		if (config.muteRanges())
		{
			addAmbient(SoundEffectID.RANGE_1, SoundEffectID.RANGE_2, SoundEffectID.COOKING_POT);
		}
		if (config.muteFortisColosseum())
		{
			addAmbient(SoundEffectID.FORTIS_COLOSSEUM_AMBIENT_1, SoundEffectID.FORTIS_COLOSSEUM_AMBIENT_2, SoundEffectID.FORTIS_COLOSSEUM_FIRE);
		}

		if (config.muteStranglewoodHowls())
		{
			addAmbient(SoundEffectID.COMMON_BACKGROUND_2, SoundEffectID.VARDORVIS_AREA);
		}

		// add the user defined ambient sounds to mute to the list manually
		for (int i : getGenericAmbientSounds())
		{
			ambientSoundsToMute.add(new AmbientSoundEffect(i, SoundEffectType.AMBIENT));
		}

		for (int[] entry : getRegionalAmbientSounds())
		{
			ambientSoundsToMute.add(new AmbientSoundEffect(entry[1], SoundEffectType.AMBIENT, entry[0]));
		}

		newAmbientSoundsToMute = new HashSet<>();
		if (config.muteNewAmbientVampyrium())
		{
			newAmbientSoundsToMute.addAll(List.of(
				AmbientSoundID.CASTLE_DRAKAN,
				AmbientSoundID.SANGVESTI,
				AmbientSoundID.SOTFA_FOREST,
				AmbientSoundID.SOTFA_FOREST_UNDERGROUND,
				AmbientSoundID.SUGADINTI_HIDEOUT_INNER,
				AmbientSoundID.SUGADINTI_HIDEOUT_OUTER,
				AmbientSoundID.CASTLE_DRAKAN_ROOF,
				AmbientSoundID.VAMPYRIUM
			));
		}
		if (config.muteNewAmbientWyrmscraig())
		{
			newAmbientSoundsToMute.addAll(List.of(
				AmbientSoundID.WYRMSCRAIG,
				AmbientSoundID.WYRMSCRAIG_UNDERGROUND
			));
		}
		if (config.muteNewAmbientTfa())
		{
			newAmbientSoundsToMute.addAll(List.of(
				AmbientSoundID.TFA_EZEKIEL_FINALE,
				AmbientSoundID.TFA_VAULT,
				AmbientSoundID.TFA_OCELLUS,
				AmbientSoundID.TFA_NEXUS,
				AmbientSoundID.TFA_LOBBY,
				AmbientSoundID.TFA_BORK,
				AmbientSoundID.TFA_XARTH,
				AmbientSoundID.TFA_DAGONHAI,
				AmbientSoundID.TFA_JELLY,
				AmbientSoundID.TFA_MOIA,
				AmbientSoundID.TFA_EZEKIEL
			));
		}

		// index everything by sound id so the hot paths don't have to scan every effect
		selectedSounds = getSelectedSounds();

		soundEffectsById = new HashMap<>();
		for (SoundEffect soundEffect : soundEffects)
		{
			soundEffectsById.computeIfAbsent(soundEffect.getId(), k -> new ArrayList<>()).add(soundEffect);
		}

		ambientSoundsToMuteById = new HashMap<>();
		for (SoundEffect soundEffect : ambientSoundsToMute)
		{
			if (soundEffect instanceof AmbientSoundEffect)
			{
				ambientSoundsToMuteById.computeIfAbsent(soundEffect.getId(), k -> new ArrayList<>()).add((AmbientSoundEffect) soundEffect);
			}
		}
	}

	private void addGeneric(int... soundIds)
	{
		addGeneric(SoundEffectType.EITHER, soundIds);
	}

	private void addGeneric(SoundEffectType type, int... soundIds)
	{
		for (int soundId : soundIds)
		{
			soundEffects.add(new GenericSoundEffect(soundId, type));
		}
	}

	private void addOtherPlayers(int... soundIds)
	{
		for (int soundId : soundIds)
		{
			soundEffects.add(new OtherPlayersSoundEffect(soundId, SoundEffectType.EITHER));
		}
	}

	private void addAnimation(int soundId, int... animationIds)
	{
		for (int animationId : animationIds)
		{
			soundEffects.add(new AnimationSoundEffect(soundId, SoundEffectType.EITHER, animationId));
		}
	}

	private void addAmbient(int... soundIds)
	{
		for (int soundId : soundIds)
		{
			ambientSoundsToMute.add(new AmbientSoundEffect(soundId, SoundEffectType.AMBIENT));
		}
	}

	private void addAmbient(int soundId, int[] randomSoundIds)
	{
		ambientSoundsToMute.add(new AmbientSoundEffect(soundId, SoundEffectType.AMBIENT, randomSoundIds));
	}

	@Subscribe
	public void onAreaSoundEffectPlayed(AreaSoundEffectPlayed areaSoundEffectPlayed)
	{
		Actor source = areaSoundEffectPlayed.getSource();
		int soundId = areaSoundEffectPlayed.getSoundId();
		if (source != client.getLocalPlayer() && source instanceof Player)
		{
			if (config.muteOthersAreaSounds())
			{
				areaSoundEffectPlayed.consume();
			}
			else if (shouldMute(soundId, SoundEffectType.AREA_SOUND_EFFECT, source))
			{
				areaSoundEffectPlayed.consume();
			}
		}
		else if (source == null)
		{
			if (soundId == SoundEffectID.PET_WALKING_THUMP && client.getVarbitValue(VarbitID.RAIDS_CLIENT_INDUNGEON) == 1)
			{
				return;
			}
			if (soundId == SoundEffectID.SKELETON_THRALL_ATTACK && config.muteThralls())
			{
				areaSoundEffectPlayed.consume();
			}
			if (shouldMute(soundId, SoundEffectType.AREA_SOUND_EFFECT, null))
			{
				areaSoundEffectPlayed.consume();
			}
		}
		else if (shouldMute(soundId, SoundEffectType.AREA_SOUND_EFFECT, source))
		{
			areaSoundEffectPlayed.consume();
		}
	}

	@Subscribe
	public void onSoundEffectPlayed(SoundEffectPlayed soundEffectPlayed)
	{
		int soundId = soundEffectPlayed.getSoundId();
		if (shouldMute(soundId, SoundEffectType.SOUND_EFFECT, soundEffectPlayed.getSource()))
		{
			soundEffectPlayed.consume();
		}
	}

	@VisibleForTesting
	public boolean shouldMute(int soundId, SoundEffectType type, @Nullable Actor source)
	{
		if (selectedSounds.contains(soundId))
		{
			return true;
		}

		// everything a pet makes goes, no matter which sound it is
		if (mutePetFollowers && isFollower(source))
		{
			return true;
		}

		// pets in the player's house are not followers, they are level 0 npcs walking around
		// (only applied in a house so level 0 npcs elsewhere are untouched)
		if (mutePetFollowers && isInPoh && source instanceof NPC && source.getCombatLevel() == 0)
		{
			return true;
		}

		List<SoundEffect> candidates = soundEffectsById.get(soundId);
		if (candidates == null)
		{
			return false;
		}

		// sort the effects for this sound into generics and animations
		boolean hasGeneric = false;
		boolean hasOtherPlayers = false;
		List<AnimationSoundEffect> animationSoundEffects = new ArrayList<>();
		for (SoundEffect s : candidates)
		{
			if (s.getSoundEffectType() != SoundEffectType.EITHER && s.getSoundEffectType() != type)
			{
				continue;
			}

			if (s instanceof GenericSoundEffect)
			{
				hasGeneric = true;
			}
			else if (s instanceof OtherPlayersSoundEffect)
			{
				hasOtherPlayers = true;
			}
			else if (s instanceof AnimationSoundEffect)
			{
				animationSoundEffects.add((AnimationSoundEffect) s);
			}
		}

		// "only others" sounds are sometimes played without a source when another player makes them,
		// so anything that is not the local player counts as someone else
		if (hasOtherPlayers && source != client.getLocalPlayer())
		{
			return true;
		}

		if (!hasGeneric && animationSoundEffects.isEmpty())
		{
			return false;
		}
		return animationSoundEffects.stream().noneMatch(s -> s.getAnimationID() == client.getLocalPlayer().getAnimation());
	}

	private static boolean isFollower(@Nullable Actor actor)
	{
		if (!(actor instanceof NPC))
		{
			return false;
		}

		NPCComposition composition = ((NPC) actor).getComposition();
		return composition != null && composition.isFollower();
	}

	// Every entry of the "Muted Sounds" config as a sound id. An entry is an id or a sound name,
	// anything else is ignored
	public Set<Integer> getSelectedSounds()
	{
		return resolveSoundIds(config.soundsToMute());
	}

	// Every plain entry of the "Muted Ambient Sound Groups" config as a sound id. An entry is an id or a sound name,
	// anything else is ignored. Entries with a region (regionid:sound) are in getRegionalAmbientSounds
	public List<Integer> getGenericAmbientSounds()
	{
		Set<Integer> soundIds = new LinkedHashSet<>();
		for (String str : Text.fromCSV(config.ambientSoundsToMute()))
		{
			if (str.contains(":"))
			{
				continue;
			}

			Integer soundId = getSoundNames().resolveSoundId(str);
			if (soundId != null)
			{
				soundIds.add(soundId);
			}
		}

		return new ArrayList<>(soundIds);
	}

	// Every regionid:soundid or regionid:soundname entry of the "Muted Ambient Sound Groups" config as
	// {regionId, soundId}, anything else is ignored
	public List<int[]> getRegionalAmbientSounds()
	{
		List<int[]> returnValues = new ArrayList<>();
		for (String str : Text.fromCSV(config.ambientSoundsToMute()))
		{
			if (!str.contains(":"))
			{
				continue;
			}

			String[] parts = str.split(":");
			if (parts.length != 2)
			{
				continue;
			}

			Integer regionId = parseInt(parts[0]);
			Integer soundId = getSoundNames().resolveSoundId(parts[1]);
			if (regionId != null && soundId != null)
			{
				returnValues.add(new int[]{regionId, soundId});
			}
		}

		return returnValues;
	}

	// The regional ambient sounds used to be in their own config. Move them into the ambient sounds config
	// so nobody loses their settings, then remove the old config
	@VisibleForTesting
	void migrate()
	{
		migrateRegionalAmbientSounds();
		migrateTeleportMode();
		migrateHumidifyMode();
		migrateMuteAll("muteMining", "muteMiningMode");
		migrateMuteAll("muteWoodcutting", "muteWoodcuttingMode");
		migrateMuteAll("muteFishing", "muteFishingMode");
		migrateMuteAll("muteFletching", "muteFletchingMode");
		migrateSplit("muteIceSpells", "muteIceSpellsImpact", "muteIceSpellsCast");
	}

	// Teleport used to be two checkboxes, "Teleport" and "Teleport (only others)", it is now a single Off / Only Others / All option
	// that reuses the "muteTeleport" key. Unchanged values are not stored, so a missing value means the old default (all: off, only others: on)
	private void migrateTeleportMode()
	{
		String all = configManager.getConfiguration(CONFIG_GROUP, "muteTeleport");
		String others = configManager.getConfiguration(CONFIG_GROUP, "muteTeleportOthers");

		// unchanged values are not stored, so only skip when neither was ever changed
		if (all == null && others == null)
		{
			return;
		}

		// a missing value means the old default: Teleport off, only others on
		boolean legacyAll = all != null && Boolean.parseBoolean(all);
		boolean legacyOthers = others == null || Boolean.parseBoolean(others);

		MuteMode mode = MuteMode.OFF;

		if (legacyOthers)
		{
			mode = MuteMode.ONLY_OTHERS;
		}
		else if (legacyAll)
		{
			mode = MuteMode.ALL;
		}

		configManager.setConfiguration(CONFIG_GROUP, "muteTeleportMode", mode);
		configManager.unsetConfiguration(CONFIG_GROUP, "muteTeleport");
		configManager.unsetConfiguration(CONFIG_GROUP, "muteTeleportOthers");
	}

	// Humidify used to be two checkboxes, "Humidify" and "Humidify (only others)", it is now a single Off / Only Others / All option
	// that reuses the "muteAreaOfEffectSpells" key. Unchanged values are not stored, so a missing value means the old default (both on).
	// "Humidify" took priority when both were on, so that is checked first
	private void migrateHumidifyMode()
	{
		String all = configManager.getConfiguration(CONFIG_GROUP, "muteAreaOfEffectSpells");
		String others = configManager.getConfiguration(CONFIG_GROUP, "muteOthersHumidfy");
		// unchanged values are not stored, so only skip when neither was ever changed
		if (all == null && others == null)
		{
			return;
		}

		// a missing value means the old default: both on
		boolean legacyAll = all == null || Boolean.parseBoolean(all);
		boolean legacyOthers = others == null || Boolean.parseBoolean(others);

		MuteMode mode = MuteMode.OFF;

		if (legacyAll)
		{
			mode = MuteMode.ALL;
		}
		else if (legacyOthers)
		{
			mode = MuteMode.ONLY_OTHERS;
		}

		configManager.setConfiguration(CONFIG_GROUP, "muteHumidifyMode", mode);
		configManager.unsetConfiguration(CONFIG_GROUP, "muteAreaOfEffectSpells");
		configManager.unsetConfiguration(CONFIG_GROUP, "muteOthersHumidfy");
	}

	// Mining, woodcutting, fishing and fletching used to be a plain checkbox under the same key, enabled meant muting everything
	private void migrateMuteAll(String oldKey, String newKey)
	{
		String value = configManager.getConfiguration(CONFIG_GROUP, oldKey);
		if (value == null)
		{
			return;
		}
		if ("true".equals(value))
		{
			configManager.setConfiguration(CONFIG_GROUP, newKey, MuteMode.ALL);
		}
		else if ("false".equals(value))
		{
			configManager.setConfiguration(CONFIG_GROUP, newKey, MuteMode.OFF);
		}

		configManager.unsetConfiguration(CONFIG_GROUP, oldKey);

	}

	// One setting was split into several, each muting part of what the old one muted. Each new setting takes the
	// old value, or keeps its default if the old one was never changed
	private void migrateSplit(String oldKey, String... newKeys)
	{
		String value = configManager.getConfiguration(CONFIG_GROUP, oldKey);
		if (value == null)
		{
			return;
		}

		for (String newKey : newKeys)
		{
			configManager.setConfiguration(CONFIG_GROUP, newKey, value);
		}
		configManager.unsetConfiguration(CONFIG_GROUP, oldKey);
	}

	private void migrateRegionalAmbientSounds()
	{
		String regional = configManager.getConfiguration(CONFIG_GROUP, LEGACY_REGIONAL_KEY);
		if (regional == null)
		{
			return;
		}

		Set<String> merged = new LinkedHashSet<>(Text.fromCSV(config.ambientSoundsToMute()));
		merged.addAll(Text.fromCSV(regional));
		if (!merged.isEmpty())
		{
			configManager.setConfiguration(CONFIG_GROUP, "ambientSoundsToMute", Text.toCSV(merged));
		}
		configManager.unsetConfiguration(CONFIG_GROUP, LEGACY_REGIONAL_KEY);
	}

	public SoundNames getSoundNames()
	{
		if (soundNames == null)
		{
			soundNames = new SoundNames(gson);
		}
		return soundNames;
	}

	private Set<Integer> resolveSoundIds(@Nullable String configSounds)
	{
		if (configSounds == null || configSounds.isEmpty())
		{
			return Collections.emptySet();
		}

		Set<Integer> soundIds = new LinkedHashSet<>();
		for (String entry : Text.fromCSV(configSounds))
		{
			soundIds.addAll(getSoundNames().resolveSoundIds(entry));
		}

		return soundIds;
	}

	@Nullable
	private static Integer parseInt(String value)
	{
		try
		{
			return Integer.parseInt(value.trim());
		}
		catch (NumberFormatException e)
		{
			return null;
		}
	}
}
