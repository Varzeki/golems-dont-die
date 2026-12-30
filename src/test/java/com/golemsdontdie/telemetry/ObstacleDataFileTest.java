package com.golemsdontdie.telemetry;

import java.io.BufferedReader;
import java.io.StringReader;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.Assert;
import org.junit.Test;

/**
 * The obstacle data file on its own, with nothing from the rest of the plugin: what a line holds,
 * how repeats are counted, and that it reads back as it was written.
 */
public class ObstacleDataFileTest
{
	/** The file's contents, or null before it is first written: the plugin's folder, in memory. */
	private String contents;

	private ObstacleDataFile.Store store()
	{
		return new ObstacleDataFile.Store()
		{
			@Override
			public boolean exists()
			{
				return contents != null;
			}

			@Override
			public BufferedReader reader()
			{
				return new BufferedReader(new StringReader(contents));
			}

			@Override
			public void write(String text)
			{
				contents = text;
			}
		};
	}

	@Test
	public void keepsOneLinePerPlayerCrossingAndCountsRepeats() throws Exception
	{
		ObstacleDataFile data = new ObstacleDataFile(store(), "test");
		data.load();
		data.add(stile(3300, 3300, 3300, 3302));
		data.add(stile(3300, 3300, 3300, 3302));
		data.add(stile(3400, 3400, 3400, 3402));
		Assert.assertEquals("the same crossing twice is one line", 2, data.playerLines());
		data.save();

		String[] line = line("P\t12345");
		Assert.assertEquals("the name, with the tab taken out", "Stile here", value("P", line, "name"));
		Assert.assertEquals("seen twice", "2", value("P", line, "seen"));
		Assert.assertEquals("the path, as cycle:along:side", "0:0:0,2:64:0,4:256:0", value("P", line, "path"));

		ObstacleDataFile reloaded = new ObstacleDataFile(store(), "test");
		reloaded.load();
		Assert.assertEquals("both lines survive a restart", 2, reloaded.playerLines());
		reloaded.add(stile(3300, 3300, 3300, 3302));
		reloaded.save();
		Assert.assertEquals("and counting carries on", "3", value("P", line("P\t12345\tStile here\tClimb-over Stile\t839,839\t3\t33\t12\t3300\t3300"), "seen"));
	}

	/**
	 * Everything kept is offered to send, including what was kept before sharing was turned on, as
	 * plain lines with the sightings not yet sent beside them. Once taken, only new sightings are
	 * offered, and that survives a restart; a post that was never taken leaves it all to go again.
	 */
	@Test
	public void sendsWhatHasNotBeenSentAndRemembersWhatHas() throws Exception
	{
		ObstacleDataFile data = new ObstacleDataFile(store(), "test");
		data.load();
		data.add(stile(3300, 3300, 3300, 3302));
		data.add(stile(3300, 3300, 3300, 3302));
		data.add(stile(3400, 3400, 3400, 3402));
		data.save();

		java.util.List<ObstacleDataFile.Unsent> first = data.unsent(10);
		Assert.assertEquals("both crossings, though nothing was ever sent before", 2, first.size());
		ObstacleDataFile.Unsent twice = first.get(0);
		Assert.assertEquals("P", twice.kind);
		Assert.assertEquals("seen twice", 2, twice.count);
		Assert.assertEquals("the line's own count as a plain mark", "1",
			value("P", ("P\t" + twice.row).split("\t", -1), "seen"));
		Assert.assertEquals("not taken, so offered again", 2, data.unsent(10).size());
		Assert.assertEquals("no more than asked for", 1, data.unsent(1).size());

		data.markSent(first);
		Assert.assertEquals("all sent", 0, data.unsent(10).size());
		Assert.assertTrue("and written down at once", contents.contains("\nS\tP12345|"));
		data.add(stile(3300, 3300, 3300, 3302));
		java.util.List<ObstacleDataFile.Unsent> again = data.unsent(10);
		Assert.assertEquals(1, again.size());
		Assert.assertEquals("only the new sighting", 1, again.get(0).count);
		Assert.assertEquals("the same line as before", twice.row, again.get(0).row);
		data.save();

		ObstacleDataFile reloaded = new ObstacleDataFile(store(), "test");
		reloaded.load();
		Assert.assertEquals("what was sent is remembered", 1, reloaded.unsent(10).size());
		Assert.assertEquals(1, reloaded.unsent(10).get(0).count);
	}

	/** What is posted: the schema, the version, and each crossing's kind, line and count. */
	@Test
	public void postsEachCrossingWithItsKindAndCount()
	{
		java.util.List<ObstacleDataFile.Unsent> batch = java.util.Collections.singletonList(
			new ObstacleDataFile.Unsent("G", "1\t2\t3", 4, "Gkey", 4));
		String json = new com.google.gson.Gson().toJson(ObstacleDataSender.body(batch, "3.1.0"));
		Assert.assertEquals("{\"schema\":" + ObstacleDataFile.SCHEMA + ",\"plugin\":\"3.1.0\",\"records\":"
			+ "[{\"kind\":\"G\",\"row\":\"1\\t2\\t3\",\"count\":4}]}", json);
	}

	@Test
	public void measuresHowFarAGolemStrayedFromItsRoute() throws Exception
	{
		ObstacleDataFile data = new ObstacleDataFile(store(), "test");
		data.load();

		// A route two tiles north. From the middle of the start tile the golem drifts half a tile to
		// the east (its right), then lands a quarter of a tile short of the middle of the end tile.
		int x = 3300 * 128 + 64;
		int y = 3300 * 128 + 64;
		int[][] drifted = {{0, x, y}, {10, x + 64, y + 128}, {20, x, y + 224}};
		data.add(new GolemCrossing(12345, 3300, 3300, 0, 3300, 3302, 0, drifted, false));
		int[][] straight = {{0, x, y}, {20, x, y + 256}};
		data.add(new GolemCrossing(12345, 3300, 3300, 0, 3300, 3302, 0, straight, true));
		Assert.assertEquals("one route, one line", 1, data.golemLines());
		data.save();

		String[] line = line("G\t12345");
		Assert.assertEquals("attempts", "2", value("G", line, "attempts"));
		Assert.assertEquals("worst distance off the line: half a tile", "64", value("G", line, "worstSide"));
		Assert.assertEquals("worst landing: a quarter of a tile short", "32", value("G", line, "worstLanding"));
		Assert.assertEquals("started on the start tile", "0", value("G", line, "worstStart"));
		Assert.assertEquals("one attempt hopped over a stone", "1", value("G", line, "overStone"));
		Assert.assertEquals("the latest path, measured along the route", "0:0:0,20:256:0", value("G", line, "path"));
	}

	@Test
	public void sideIsNegativeToTheLeft()
	{
		// Facing north, east is to the right and west to the left.
		Assert.assertArrayEquals(new int[]{0, 64}, ObstacleDataFile.alongAndSide(64, 0, 0, 256));
		Assert.assertArrayEquals(new int[]{0, -64}, ObstacleDataFile.alongAndSide(-64, 0, 0, 256));
		Assert.assertArrayEquals(new int[]{128, 0}, ObstacleDataFile.alongAndSide(0, 128, 0, 256));
	}

	/**
	 * A file from the schema before is kept, not replaced: its player lines get the two new columns
	 * blank, its golem lines and what it had sent carry over, and it is written back in this schema.
	 */
	@Test
	public void aFileFromTheSchemaBeforeIsKept() throws Exception
	{
		String oldPlayer = "P\t12345\tStile\tClimb-over Stile\t839\t3\t33\t12\t3300\t3300\t0\t3300"
			+ "\t3302\t0\t0\t2\t0\t5\t0\t0:839\t0:0:0,2:64:0";
		String oldGolem = "G\t62250\t2539\t2215\t0\t2537\t2215\t0\t4\t11\t255\t0\t0\t0:0:0";
		contents = "#schema\t3\n" + oldPlayer + "\n" + oldGolem + "\nS\tP12345|839|3300,3300,0>3300,3302,0\t5\n";
		ObstacleDataFile data = new ObstacleDataFile(store(), "test");
		data.load();
		Assert.assertEquals(1, data.playerLines());
		Assert.assertEquals(1, data.golemLines());
		Assert.assertEquals("what was sent carries over", 0, data.unsent(10).stream().filter(u -> u.kind.equals("P")).count());
		data.save();
		Assert.assertTrue(contents.contains("#schema\t" + ObstacleDataFile.SCHEMA + "\n"));
		String[] line = line("P\t12345");
		Assert.assertEquals("seen", "5", value("P", line, "seen"));
		Assert.assertEquals("not recorded then", "", value("P", line, "fromInstance"));
		Assert.assertEquals("", value("P", line, "toInstance"));
	}

	/** A player's path carries the keyframe at each sample, and each animation change its starting frame. */
	@Test
	public void keyframesAndStartingFramesAreKept() throws Exception
	{
		ObstacleDataFile data = new ObstacleDataFile(store(), "test");
		data.load();
		data.add(new PlayerCrossing(777, "Stone", "Jump-to Stone", new int[]{769}, 2, 10, 20, 3000, 3000, 0, 3002, 3000, 0,
			2, 0, true, new int[][]{{0, 0, 0, -1}, {2, 128, 0, 3}}, new int[][]{{0, 769, 4}}, 0, true, false));
		data.save();
		String[] line = line("P\t777");
		Assert.assertEquals("0:0:0:-1,2:128:0:3", value("P", line, "path"));
		Assert.assertEquals("0:769:4", value("P", line, "animationChanges"));
		Assert.assertEquals("1", value("P", line, "fromInstance"));
		Assert.assertEquals("0", value("P", line, "toInstance"));
	}

	@Test
	public void aFileFromAnotherSchemaIsReplacedNotMisread() throws Exception
	{
		contents = "#schema\t1\nP\t1\t2\t3\n";
		ObstacleDataFile data = new ObstacleDataFile(store(), "test");
		data.load();
		Assert.assertEquals(0, data.playerLines());
	}

	/** A column of a line, by the name the file's own header gives it. */
	private String value(String kind, String[] line, String name) throws Exception
	{
		String[] names = line("#" + kind + "\t");
		for (int i = 0; i < names.length; i++)
		{
			if (names[i].equals(name))
			{
				return line[i];
			}
		}
		throw new AssertionError("no column " + name);
	}

	private String[] line(String startingWith) throws Exception
	{
		for (String line : contents.split("\n"))
		{
			if (line.startsWith(startingWith))
			{
				return line.replace("\r", "").split("\t", -1);
			}
		}
		throw new AssertionError("no line starting " + startingWith);
	}

	private static PlayerCrossing stile(int fromX, int fromY, int toX, int toY)
	{
		return new PlayerCrossing(12345, "Stile\there", "Climb-over Stile", new int[]{839, 839}, 3, 33, 12,
			fromX, fromY, 0, toX, toY, 0, 0, 2, false,
			new int[][]{{0, 0, 0}, {2, 64, 0}, {4, 256, 0}}, new int[][]{{0, 839}}, 0, false, false);
	}

	@Test(timeout = 20_000)
	public void writingHoldsNobodyUp()
	{
		ObstacleDataFile[] data = new ObstacleDataFile[1];
		boolean[] waited = {false};
		int[] writes = {0};
		data[0] = new ObstacleDataFile(new ObstacleDataFile.Store()
		{
			@Override
			public boolean exists()
			{
				return false;
			}

			@Override
			public BufferedReader reader()
			{
				throw new AssertionError("no file to read");
			}

			@Override
			public void write(String text)
			{
				writes[0]++;
				try
				{
					CompletableFuture.runAsync(() -> data[0].unsent(1)).get(5, TimeUnit.SECONDS);
				}
				catch (Exception e)
				{
					waited[0] = true;
				}
			}
		}, "test");
		data[0].markSent(Collections.emptyList());
		Assert.assertEquals(1, writes[0]);
		Assert.assertFalse("the file was locked while it was written", waited[0]);
	}
}
