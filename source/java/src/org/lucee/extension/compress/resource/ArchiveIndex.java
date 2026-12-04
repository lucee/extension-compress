/**
 *
 * Copyright (c) 2026, Lucee Association Switzerland. All rights reserved.
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either 
 * version 2.1 of the License, or (at your option) any later version.
 * 
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 * 
 * You should have received a copy of the GNU Lesser General Public 
 * License along with this library.  If not, see <http://www.gnu.org/licenses/>.
 * 
 **/
package org.lucee.extension.compress.resource;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.SoftReference;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarFile;
import org.lucee.extension.compress.CompressUtil;
import org.lucee.extension.compress.util.StringUtil;

import lucee.commons.io.res.Resource;
import lucee.loader.engine.CFMLEngine;
import lucee.loader.engine.CFMLEngineFactory;
import lucee.runtime.config.Config;

/**
 * Read-only view of a local tar or tgz archive. Lookups (exists, size, listing) are answered from an
 * in-memory entry table that is built by reading the entry headers once. Nothing is written to disk
 * for a lookup. Reading an entry streams its bytes directly from the archive (tar), or from a single
 * decompressed copy of the archive that is created on the first read (tgz).
 */
public final class ArchiveIndex {

	public static final int FORMAT_TAR = CompressUtil.FORMAT_TAR;
	public static final int FORMAT_TGZ = CompressUtil.FORMAT_TGZ;

	private static final int BUFFER_SIZE = 65536;
	private static final Map<String, SoftReference<ArchiveIndex>> indexes = new ConcurrentHashMap<String, SoftReference<ArchiveIndex>>();

	private final File file;
	private final int format;
	private final boolean caseSensitive;
	private final long lastModified;
	private final long length;
	private final Map<String, Entry> entries;
	private final IOException error;

	// tgz only: decompressed copy of the archive, created on first read
	private volatile File dataFile;
	private volatile Map<String, long[]> dataOffsets;

	public static final class Entry {
		final String name;
		final boolean directory;
		final long size;
		final long lastModified;
		final int mode;
		long offset = -1;
		boolean sparse;
		final Map<String, String> children; // key -> display name

		Entry(String name, boolean directory, long size, long lastModified, int mode) {
			this.name = name;
			this.directory = directory;
			this.size = size;
			this.lastModified = lastModified;
			this.mode = mode;
			this.children = directory ? new LinkedHashMap<String, String>() : null;
		}

		public boolean isDirectory() {
			return directory;
		}

		public long getSize() {
			return directory ? 0 : size;
		}

		public long getLastModified() {
			return lastModified;
		}

		public int getMode() {
			return mode;
		}

		public String[] list() {
			if (!directory) return null;
			return children.values().toArray(new String[children.size()]);
		}
	}

	private ArchiveIndex(File file, int format, boolean caseSensitive, long lastModified, long length) {
		this.file = file;
		this.format = format;
		this.caseSensitive = caseSensitive;
		this.lastModified = lastModified;
		this.length = length;
		Map<String, Entry> map = new HashMap<String, Entry>();
		map.put("", new Entry("", true, 0, lastModified, 0555));
		IOException err = null;
		try {
			if (format == FORMAT_TAR) indexTar(map);
			else indexTgz(map);
		}
		catch (IOException e) {
			err = e;
		}
		catch (RuntimeException e) {
			err = new IOException("failed to read archive [" + file + "]", e);
		}
		this.entries = map;
		this.error = err;
	}

	/**
	 * returns the index for the given archive, or null when the archive does not exist (or is not a
	 * regular file). The archive is never created.
	 */
	public static ArchiveIndex get(File file, int format, boolean caseSensitive) {
		long lm, len;
		try {
			// one file system call for existence, type, time and size
			BasicFileAttributes attrs = Files.readAttributes(file.toPath(), BasicFileAttributes.class);
			if (!attrs.isRegularFile()) return null;
			lm = attrs.lastModifiedTime().toMillis();
			len = attrs.size();
		}
		catch (IOException e) {
			return null;
		}
		String key = format + ":" + caseSensitive + ":" + file.getAbsolutePath();
		SoftReference<ArchiveIndex> ref = indexes.get(key);
		ArchiveIndex idx = ref == null ? null : ref.get();
		if (idx != null && idx.lastModified == lm && idx.length == len) return idx;
		synchronized (CompressUtil.createToken("archive-index", key)) {
			ref = indexes.get(key);
			idx = ref == null ? null : ref.get();
			if (idx != null && idx.lastModified == lm && idx.length == len) return idx;
			ArchiveIndex old = idx;
			idx = new ArchiveIndex(file, format, caseSensitive, lm, len);
			indexes.put(key, new SoftReference<ArchiveIndex>(idx));
			if (old != null) old.release();
		}
		return idx;
	}

	public IOException getError() {
		return error;
	}

	public Entry getEntry(String path) {
		if (error != null) return null;
		String n = normalize(path);
		if (n == null) return null;
		return entries.get(key(n));
	}

	private String key(String normalized) {
		return caseSensitive ? normalized : normalized.toLowerCase(Locale.ROOT);
	}

	/**
	 * normalizes an entry or lookup path to the form "a/b/c" (root is ""), returns null for a path
	 * containing ".." segments.
	 */
	static String normalize(String name) {
		if (name == null) return null;
		name = name.replace('\\', '/');
		StringBuilder sb = new StringBuilder(name.length());
		int start = 0, len = name.length();
		while (start <= len) {
			int end = name.indexOf('/', start);
			if (end == -1) end = len;
			String seg = name.substring(start, end);
			if (seg.length() > 0 && !".".equals(seg)) {
				if ("..".equals(seg)) return null;
				if (sb.length() > 0) sb.append('/');
				sb.append(seg);
			}
			start = end + 1;
		}
		return sb.toString();
	}

	private void add(Map<String, Entry> map, TarArchiveEntry te, boolean withOffset) {
		boolean dir = te.isDirectory();
		if (!dir && !te.isFile()) return; // links, devices, fifos
		String n = normalize(te.getName());
		if (n == null || n.isEmpty()) return;
		Date d = te.getModTime();
		long lm = d == null ? lastModified : d.getTime();
		Entry e = new Entry(n, dir, te.getSize(), lm, te.getMode() == 0 ? (dir ? 0755 : 0644) : te.getMode());
		if (withOffset) {
			e.offset = te.getDataOffset();
			e.sparse = te.isSparse();
		}
		String k = key(n);
		Entry existing = map.get(k);
		if (existing != null && existing.directory && dir) return; // keep implicit dir with its children
		if (existing != null && existing.directory && !dir) return; // a file can not replace a directory
		if (existing != null && !existing.directory && dir) return; // a directory can not replace a file
		map.put(k, e);
		addToParents(map, n, k);
	}

	private void addToParents(Map<String, Entry> map, String n, String k) {
		while (true) {
			int i = n.lastIndexOf('/');
			String pn = i == -1 ? "" : n.substring(0, i);
			String pk = i == -1 ? "" : k.substring(0, i);
			String child = i == -1 ? n : n.substring(i + 1);
			String childKey = i == -1 ? k : k.substring(i + 1);
			Entry p = map.get(pk);
			boolean created = false;
			if (p == null) {
				p = new Entry(pn, true, 0, lastModified, 0755);
				map.put(pk, p);
				created = true;
			}
			else if (!p.directory) return; // file used as directory, ignore the child
			if (!p.children.containsKey(childKey)) p.children.put(childKey, child);
			if (!created || pk.isEmpty()) return;
			n = pn;
			k = pk;
		}
	}

	private void indexTar(Map<String, Entry> map) throws IOException {
		try (TarFile tf = new TarFile(file)) {
			for (TarArchiveEntry te: tf.getEntries()) {
				add(map, te, true);
			}
		}
	}

	private void indexTgz(Map<String, Entry> map) throws IOException {
		try (TarArchiveInputStream tis = new TarArchiveInputStream(new GZIPInputStream(new BufferedInputStream(new FileInputStream(file), BUFFER_SIZE), BUFFER_SIZE))) {
			TarArchiveEntry te;
			while ((te = tis.getNextEntry()) != null) {
				add(map, te, false);
			}
		}
	}

	/**
	 * opens a stream on the content of a file entry
	 */
	public InputStream getInputStream(String path) throws IOException {
		if (error != null) throw new IOException("failed to read archive [" + file + "]", error);
		Entry e = getEntry(path);
		if (e == null) throw new IOException("entry [" + path + "] does not exist in archive [" + file + "]");
		if (e.directory) throw new IOException("entry [" + path + "] in archive [" + file + "] is a directory");

		File df;
		long offset;
		boolean sparse;
		if (format == FORMAT_TAR) {
			df = file;
			offset = e.offset;
			sparse = e.sparse;
		}
		else {
			Map<String, long[]> offsets = getTgzData();
			long[] o = offsets.get(key(e.name));
			if (o == null) throw new IOException("entry [" + path + "] does not exist in archive [" + file + "]");
			df = dataFile;
			offset = o[0];
			sparse = o[1] == 1;
		}
		if (sparse || offset < 0) return openWithTarFile(df, e.name);
		FileChannel ch = FileChannel.open(df.toPath(), StandardOpenOption.READ);
		return new EntryInputStream(ch, offset, e.size);
	}

	private InputStream openWithTarFile(File df, String name) throws IOException {
		final TarFile tf = new TarFile(df);
		try {
			String k = key(name);
			for (TarArchiveEntry te: tf.getEntries()) {
				if (!te.isFile()) continue;
				String n = normalize(te.getName());
				if (n != null && k.equals(key(n))) {
					final InputStream is = tf.getInputStream(te);
					return new java.io.FilterInputStream(is) {
						@Override
						public void close() throws IOException {
							try {
								super.close();
							}
							finally {
								tf.close();
							}
						}
					};
				}
			}
		}
		catch (IOException | RuntimeException ex) {
			tf.close();
			throw ex;
		}
		tf.close();
		throw new IOException("entry [" + name + "] does not exist in archive [" + file + "]");
	}

	private Map<String, long[]> getTgzData() throws IOException {
		Map<String, long[]> offsets = dataOffsets;
		if (offsets != null && dataFile != null && dataFile.isFile()) return offsets;
		synchronized (this) {
			offsets = dataOffsets;
			if (offsets != null && dataFile != null && dataFile.isFile()) return offsets;
			File tar = new File(getTempDirectory(), "tgz-" + StringUtil.create64BitHashAsString(file.getAbsolutePath() + ":" + lastModified + ":" + length) + ".tar");
			if (!tar.isFile()) {
				File part = new File(tar.getPath() + "." + Thread.currentThread().getId() + ".part");
				try (InputStream is = new GZIPInputStream(new BufferedInputStream(new FileInputStream(file), BUFFER_SIZE), BUFFER_SIZE);
						OutputStream os = new FileOutputStream(part)) {
					byte[] buffer = new byte[BUFFER_SIZE];
					int len;
					while ((len = is.read(buffer)) != -1) {
						os.write(buffer, 0, len);
					}
				}
				catch (IOException | RuntimeException ex) {
					part.delete();
					throw ex;
				}
				try {
					Files.move(part.toPath(), tar.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
				}
				catch (IOException ex) {
					Files.move(part.toPath(), tar.toPath(), StandardCopyOption.REPLACE_EXISTING);
				}
				tar.deleteOnExit();
			}
			offsets = new HashMap<String, long[]>();
			try (TarFile tf = new TarFile(tar)) {
				for (TarArchiveEntry te: tf.getEntries()) {
					if (!te.isFile()) continue;
					String n = normalize(te.getName());
					if (n == null || n.isEmpty()) continue;
					offsets.put(key(n), new long[] { te.getDataOffset(), te.isSparse() ? 1 : 0 });
				}
			}
			dataFile = tar;
			dataOffsets = offsets;
			return offsets;
		}
	}

	private void release() {
		File df = dataFile;
		dataFile = null;
		dataOffsets = null;
		if (df != null) df.delete();
	}

	private static File getTempDirectory() throws IOException {
		CFMLEngine eng = CFMLEngineFactory.getInstance();
		Resource temp = null;
		Config config = eng.getThreadConfig();
		if (config != null) temp = config.getTempDirectory();
		if (temp == null) temp = eng.getSystemUtil().getTempDirectory();
		File dir = new File(new File(temp.getAbsolutePath()), "compress");
		if (!dir.isDirectory()) dir.mkdirs();
		return dir;
	}

	/**
	 * stream over a slice of a file
	 */
	private static final class EntryInputStream extends InputStream {
		private final FileChannel ch;
		private long pos;
		private final long end;
		private final ByteBuffer single = ByteBuffer.allocate(1);

		EntryInputStream(FileChannel ch, long offset, long size) {
			this.ch = ch;
			this.pos = offset;
			this.end = offset + size;
		}

		@Override
		public int read() throws IOException {
			if (pos >= end) return -1;
			single.clear();
			int r = ch.read(single, pos);
			if (r <= 0) return -1;
			pos++;
			return single.get(0) & 0xff;
		}

		@Override
		public int read(byte[] b, int off, int len) throws IOException {
			if (len == 0) return 0;
			if (pos >= end) return -1;
			int max = (int) Math.min(len, end - pos);
			int r = ch.read(ByteBuffer.wrap(b, off, max), pos);
			if (r <= 0) return -1;
			pos += r;
			return r;
		}

		@Override
		public long skip(long n) {
			if (n <= 0) return 0;
			long s = Math.min(n, end - pos);
			pos += s;
			return s;
		}

		@Override
		public int available() {
			return (int) Math.min(Integer.MAX_VALUE, end - pos);
		}

		@Override
		public void close() throws IOException {
			ch.close();
		}
	}
}
