/**
 * Copyright (c) 2014, the Railo Company Ltd.
 * Copyright (c) 2015, Lucee Association Switzerland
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
 */
package org.lucee.extension.compress.resource;

import java.io.File;
import java.io.IOException;
import java.util.Map;


import lucee.commons.io.res.Resource;
import lucee.commons.io.res.ResourceProvider;
import lucee.commons.io.res.Resources;
import lucee.loader.engine.CFMLEngine;
import lucee.loader.engine.CFMLEngineFactory;
import lucee.loader.util.Util;
import lucee.runtime.PageContext;
import lucee.runtime.util.Cast;

public abstract class CompressResourceProvider implements ResourceProvider {

	private static final long serialVersionUID = 5930090603192203086L;

	private Resources resources;
	protected String scheme = null;
	protected boolean caseSensitive = true;
	boolean async = true;
	private long lockTimeout = 10000;
	private Map arguments;

	@Override
	public ResourceProvider init(String scheme, Map arguments) {
		if (!Util.isEmpty(scheme)) this.scheme = scheme;
		if (arguments != null) {
			Cast caster = CFMLEngineFactory.getInstance().getCastUtil();
			this.arguments = arguments;
			// case-sensitive
			String strCaseSensitive = (String) arguments.get("case-sensitive");
			if (strCaseSensitive != null) {
				caseSensitive = caster.toBooleanValue(strCaseSensitive, true);
			}

			// sync
			String strASync = (String) arguments.get("asynchronus");
			if (strASync == null) strASync = (String) arguments.get("async");
			if (strASync != null) {
				async = caster.toBooleanValue(strASync, true);
			}

			// lock-timeout
			String strTimeout = (String) arguments.get("lock-timeout");
			if (strTimeout != null) {
				lockTimeout = caster.toLongValue(arguments.get("lock-timeout"), lockTimeout);
			}
		}
		return this;
	}

	public ResourceProvider init(String scheme, boolean caseSensitive, boolean async) {
		if (!Util.isEmpty(scheme)) this.scheme = scheme;
		this.caseSensitive = caseSensitive;
		this.async = async;
		return this;
	}

	@Override
	public Resource getResource(String path) {
		CFMLEngine eng = CFMLEngineFactory.getInstance();
		path = eng.getResourceUtil().removeScheme(scheme, path);
		int index = path.lastIndexOf('!');
		String archivePath = index == -1 ? path : path.substring(0, index);
		String inner = index == -1 ? "/" : path.substring(index + 1);
		try {
			Resource archive = toLocalResource(archivePath);
			return new CompressResource(this, archive, new File(archive.getAbsolutePath()), inner, caseSensitive);
		}
		catch (IOException e) {
			throw eng.getCastUtil().toPageRuntimeException(e);
		}
	}

	/**
	 * resolves the archive path, the archive has to be a file on the local file system
	 */
	private Resource toLocalResource(String path) throws IOException {
		int i = path.indexOf("://");
		if (i > 0 && !"file".equalsIgnoreCase(path.substring(0, i))) {
			throw new IOException("the archive of a [" + scheme + "] resource must be a local file, [" + path + "] is not supported");
		}
		Resource res = toResource(path);
		if (res == null || res.getResourceProvider() == null || !"file".equalsIgnoreCase(res.getResourceProvider().getScheme())) {
			throw new IOException("the archive of a [" + scheme + "] resource must be a local file, [" + path + "] is not supported");
		}
		return res;
	}

	private Resource toResource(String path) {
		PageContext pc = CFMLEngineFactory.getInstance().getThreadPageContext();
		if (pc != null) {
			return CFMLEngineFactory.getInstance().getResourceUtil().toResourceNotExisting(pc, path, true, false);
		}
		return resources.getResource(path);
	}

	/**
	 * returns the entry index of the archive, null when the archive does not exist
	 */
	public abstract ArchiveIndex getIndex(File file);

	@Override
	public String getScheme() {
		return scheme;
	}

	@Override
	public void setResources(Resources resources) {
		this.resources = resources;
	}

	@Override
	public void lock(Resource res) throws IOException {
		// TODO
	}

	@Override
	public void unlock(Resource res) {
		// TODO
	}

	@Override
	public void read(Resource res) throws IOException {
		// TODO
	}

	@Override
	public Map getArguments() {
		return arguments;
	}

	public char getSeparator() {
		return '/';
	}
}