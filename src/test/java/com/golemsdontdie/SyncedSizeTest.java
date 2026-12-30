package com.golemsdontdie;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SyncedSizeTest
{
	private static final int MAX_VALUE_LENGTH = 262144;

	private static String wholeMap(int regions) throws IOException
	{
		Random random = new Random(1);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (DataOutputStream data = new DataOutputStream(new GZIPOutputStream(out)))
		{
			data.writeInt(GolemContent.WYRMSCRAIG_REGION);
			data.writeInt(regions);
			for (int i = 0; i < regions; i++)
			{
				data.writeLong((long) region(i) << 8);
				for (int word = 0; word < 128; word++)
				{
					data.writeLong(word < 48 ? random.nextLong() : 0);
				}
			}
			data.writeInt(0);
		}
		return Base64.getEncoder().encodeToString(out.toByteArray());
	}

	private static int region(int i)
	{
		return 20 + i / 100 << 8 | 40 + i % 100;
	}

	private static IslandMemory load(Map<String, String> settings)
	{
		IslandMemory memory = new IslandMemory();
		memory.deserialise(settings::get);
		return memory;
	}

	@Test
	public void aMapTooBigForOneValueIsSharedOut() throws Exception
	{
		Map<String, String> old = Collections.singletonMap(IslandMemory.MAP_KEY, wholeMap(1000));
		assertTrue("not too big to begin with", old.get(IslandMemory.MAP_KEY).length() >= MAX_VALUE_LENGTH);
		Map<String, String> saved = load(old).serialise();
		for (Map.Entry<String, String> part : saved.entrySet())
		{
			assertTrue(part.getKey() + " is too big to sync", part.getValue().length() < MAX_VALUE_LENGTH);
		}
		IslandMemory again = load(saved);
		for (int i = 0; i < 1000; i++)
		{
			assertTrue("lost region " + region(i), again.holds(region(i), 0));
		}
		assertEquals("saving again changed it", saved, again.serialise());
	}

	@Test
	public void aDamagedPartCostsOnlyItself() throws Exception
	{
		Map<String, String> saved = new HashMap<>(load(
			Collections.singletonMap(IslandMemory.MAP_KEY, wholeMap(16))).serialise());
		saved.put(IslandMemory.partKey(region(0) % IslandMemory.PARTS), "not a map");
		IslandMemory memory = load(saved);
		assertFalse(memory.holds(region(0), 0));
		assertTrue(memory.holds(region(1), 0));
	}

	@Test
	public void motionsSavedAsTextStillLoad()
	{
		StringBuilder text = new StringBuilder();
		StringBuilder steps = new StringBuilder("0");
		for (int i = 1; i < 800; i++)
		{
			steps.append(',').append(i / 8);
		}
		for (int object = 1; object <= 200; object++)
		{
			text.append(object == 1 ? "" : ";").append(object).append("=1600|").append(steps).append('|').append(steps)
				.append("|0:828:0|-1|");
		}
		assertTrue("not too big to begin with", text.length() >= MAX_VALUE_LENGTH);
		ObstacleKnowledge old = new ObstacleKnowledge();
		old.deserialiseCurves(text.toString());
		String saved = old.serialiseCurves();
		assertTrue("too big to sync", saved.length() < MAX_VALUE_LENGTH);
		assertTrue("nothing was loaded", saved.length() > 1000);
		ObstacleKnowledge again = new ObstacleKnowledge();
		again.deserialiseCurves(saved);
		assertEquals(saved, again.serialiseCurves());
	}
}
