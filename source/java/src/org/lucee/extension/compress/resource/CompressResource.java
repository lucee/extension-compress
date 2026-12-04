
package org.lucee.extension.compress.resource;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

import lucee.commons.io.res.Resource;
import lucee.commons.io.res.ResourceProvider;
import lucee.loader.engine.CFMLEngineFactory;
import lucee.loader.util.Util;

/**
 * a file or directory inside a tar or tgz archive. These resources are read-only, every modifying
 * operation fails with an IOException and leaves the archive untouched.
 */
public final class CompressResource extends ResourceSupport {

	private final CompressResourceProvider provider;
	private final Resource archive;
	private final File archiveFile;
	private final String path;
	private final String name;
	private final String parent;
	private final boolean caseSensitive;

	CompressResource(CompressResourceProvider provider, Resource archive, File archiveFile, String path, boolean caseSensitive) {
		if (Util.isEmpty(path)) path = "/";
		if (!path.startsWith("/")) path = "/".concat(path);
		this.provider = provider;
		this.archive = archive;
		this.archiveFile = archiveFile;
		this.path = path;

		if ("/".equals(path)) {
			this.parent = null;
			this.name = "";
		}
		else {
			String[] pn = CFMLEngineFactory.getInstance().getResourceUtil().translatePathName(path);
			this.parent = pn[0];
			this.name = pn[1];
		}
		this.caseSensitive = caseSensitive;
	}

	private ArchiveIndex getIndex() {
		return provider.getIndex(archiveFile);
	}

	private ArchiveIndex.Entry getEntry() {
		ArchiveIndex idx = getIndex();
		return idx == null ? null : idx.getEntry(path);
	}

	private IOException readOnly() {
		return new IOException("resource [" + getPath() + "] is read-only, [" + provider.getScheme() + "] archives can not be modified through the resource");
	}

	@Override
	public boolean exists() {
		return getEntry() != null;
	}

	@Override
	public InputStream getInputStream() throws IOException {
		CFMLEngineFactory.getInstance().getResourceUtil().checkGetInputStreamOK(this);
		ArchiveIndex idx = getIndex();
		if (idx == null) throw new IOException("archive [" + archive + "] does not exist");
		return idx.getInputStream(path);
	}

	public Resource getCompressResource() {
		return archive;
	}

	public String getCompressPath() {
		return path;
	}

	@Override
	public String getName() {
		return name;
	}

	@Override
	public String getParent() {
		if (Util.isEmpty(parent)) return null;
		return provider.getScheme().concat("://").concat(archive.getPath()).concat("!").concat(parent);
	}

	@Override
	public Resource getParentResource() {
		if (Util.isEmpty(parent)) return null;
		return new CompressResource(provider, archive, archiveFile, parent, caseSensitive);
	}

	@Override
	public String getPath() {
		return provider.getScheme().concat("://").concat(archive.getPath()).concat("!").concat(path);
	}

	@Override
	public Resource getRealResource(String realpath) {
		realpath = CFMLEngineFactory.getInstance().getResourceUtil().merge(path, realpath);
		if (realpath.startsWith("../")) return null;
		return new CompressResource(provider, archive, archiveFile, realpath, caseSensitive);
	}

	@Override
	public ResourceProvider getResourceProvider() {
		return provider;
	}

	@Override
	public boolean isAbsolute() {
		return true;
	}

	@Override
	public boolean isDirectory() {
		ArchiveIndex.Entry e = getEntry();
		return e != null && e.isDirectory();
	}

	@Override
	public boolean isFile() {
		ArchiveIndex.Entry e = getEntry();
		return e != null && !e.isDirectory();
	}

	@Override
	public boolean isReadable() {
		return exists();
	}

	@Override
	public boolean isWriteable() {
		return false;
	}

	@Override
	public long lastModified() {
		ArchiveIndex.Entry e = getEntry();
		return e == null ? 0 : e.getLastModified();
	}

	@Override
	public long length() {
		ArchiveIndex.Entry e = getEntry();
		return e == null ? 0 : e.getSize();
	}

	@Override
	public Resource[] listResources() {
		String[] names = list();
		if (names == null) return null;
		String base = "/".equals(path) ? "/" : path.concat("/");
		Resource[] children = new Resource[names.length];
		for (int i = 0; i < children.length; i++) {
			children[i] = new CompressResource(provider, archive, archiveFile, base.concat(names[i]), caseSensitive);
		}
		return children;
	}

	@Override
	public String[] list() {
		ArchiveIndex.Entry e = getEntry();
		return e == null ? null : e.list();
	}

	@Override
	public void remove(boolean force) throws IOException {
		throw readOnly();
	}

	@Override
	public void moveTo(Resource dest) throws IOException {
		throw readOnly();
	}

	@Override
	public boolean setLastModified(long time) {
		return false;
	}

	@Override
	public void createDirectory(boolean createParentWhenNotExists) throws IOException {
		throw readOnly();
	}

	@Override
	public void createFile(boolean createParentWhenNotExists) throws IOException {
		throw readOnly();
	}

	@Override
	public OutputStream getOutputStream() throws IOException {
		throw readOnly();
	}

	@Override
	public OutputStream getOutputStream(boolean append) throws IOException {
		throw readOnly();
	}

	@Override
	public int getMode() {
		ArchiveIndex.Entry e = getEntry();
		if (e == null) return 0;
		return e.getMode() & 07555; // no write bits, the resource is read-only
	}

	@Override
	public void setMode(int mode) throws IOException {
		throw readOnly();
	}

	@Override
	public boolean setReadable(boolean value) {
		return false;
	}

	@Override
	public boolean setWritable(boolean value) {
		return false;
	}
}
