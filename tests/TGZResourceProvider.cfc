<!--- 
 *
 * Copyright (c) 2015, Lucee Assosication Switzerland. All rights reserved.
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
 ---><cfscript>
component extends="org.lucee.cfml.test.LuceeTestCase" labels="compress"	{
	
	function run( testResults , testBox ) {
		describe( title="Test suite for TGZ virtual file system", body=function() {
			
			it(title="check if the tar resource provider is installed", body = function( currentSpec ) {
				expect(	getClassFor("tgz") ).toBe( "org.lucee.extension.compress.resource.TGZResourceProvider" );
			});

			it(title="test TGZ file operations - fileRead, writes fail (read-only)", body = function( currentSpec ) {
				testTGZFileOperations();
			});
			
			it(title="test TGZ directory operations - directoryList, directoryCreate fails (read-only)", body = function( currentSpec ) {
				testTGZDirectoryOperations();
			});
			
			it(title="test TGZ fileExists, fileDelete fails (read-only)", body = function( currentSpec ) {
				testTGZFileExistsAndDelete();
			});
			
			it(title="test TGZ nested directory structure", body = function( currentSpec ) {
				testTGZNestedStructure();
			});

		});
	}

	private function testTGZFileOperations() localMode=true {
		var tempDir = getTempDirectory() & "tgz_test_" & getTickCount() & "/";
		var tgzFile = tempDir & "test.tgz";
		var phrase1 = "Just some content.";
		var phrase2 = " Some more content.";
		
		try {
			// Create temp directory
			directoryCreate(tempDir);
			
			// Create initial file to compress
			var initialFile = tempDir & "initial.txt";
			fileWrite(initialFile, "initial");
			
			// Create TGZ archive using compress function
			compress("tgz", tempDir, tgzFile,false);
			
			// writing into the TGZ fails, the archive is read-only
			var pathInTGZ = "tgz://#tgzFile#!/testfile.txt";
			var before = hash(fileReadBinary(tgzFile));
			expect( function(){ fileWrite(pathInTGZ, phrase1); } ).toThrow();
			expect( function(){ fileAppend(pathInTGZ, phrase2); } ).toThrow();
			assertFalse(fileExists(pathInTGZ));
			assertEquals(before, hash(fileReadBinary(tgzFile)));

			// existing entries can be read
			assertEquals("initial", fileRead("tgz://#tgzFile#!/initial.txt"));
		}
		finally {
			if (directoryExists(tempDir)) {
				try{directoryDelete(tempDir, true);}catch(ex) {}
			}
		}
	}

	private function testTGZDirectoryOperations() localMode=true {
		var tempDir = getTempDirectory() & "tgz_test_" & getTickCount() & "/";
		var tgzFile = tempDir & "test.tgz";
		
		try {
			// Create temp directory with some structure
			directoryCreate(tempDir);
			directoryCreate(tempDir & "subfolder/");
			fileWrite(tempDir & "file1.txt", "content1");
			fileWrite(tempDir & "subfolder/file2.txt", "content2");
			
			// Create TGZ archive using compress function
			compress("tgz", tempDir, tgzFile,false);
			
			// Test directory list at root
			var pathInTGZ = "tgz://#tgzFile#!/";
			var dirList = directoryList(pathInTGZ);
			assertTrue(arrayLen(dirList) > 0);
			
			// Test directory list in subfolder
			var subfolderPath = "tgz://#tgzFile#!/subfolder/";
			var subDirList = directoryList(subfolderPath);
			assertTrue(arrayLen(subDirList) > 0);
			
			// the archive is read-only, creating a directory fails
			var newDirPath = "tgz://#tgzFile#!/newdir/";
			expect( function(){ directoryCreate(newDirPath); } ).toThrow();
			assertFalse(directoryExists(newDirPath));
		}
		finally {
			if (directoryExists(tempDir)) {
				try{directoryDelete(tempDir, true);}catch(ex) {}
			}
		}
	}

	private function testTGZFileExistsAndDelete() localMode=true {
		var tempDir = getTempDirectory() & "tgz_test_" & getTickCount() & "/";
		var tgzFile = tempDir & "test.tgz";
		
		try {
			// Create temp directory and file
			directoryCreate(tempDir);
			fileWrite(tempDir & "test.txt", "test content");
			
			// Create TGZ archive using compress function
			compress("tgz", tempDir, tgzFile,false);
			
			// Test fileExists
			var pathInTGZ = "tgz://#tgzFile#!/test.txt";
			assertTrue(fileExists(pathInTGZ));
			
			// Test for non-existent file
			var nonExistentPath = "tgz://#tgzFile#!/nonexistent.txt";
			assertFalse(fileExists(nonExistentPath));
			
			// the archive is read-only, deleting an entry fails
			expect( function(){ fileDelete(pathInTGZ); } ).toThrow();
			assertTrue(fileExists(pathInTGZ));
		}
		finally {
			if (directoryExists(tempDir)) {
				try{directoryDelete(tempDir, true);}catch(ex) {}
			}
		}
	}

	private function testTGZNestedStructure() localMode=true {
		var tempDir = getTempDirectory() & "tgz_test_" & getTickCount() & "/";
		var tgzFile = tempDir & "test.tgz";
		
		try {
			// Create nested directory structure
			directoryCreate(tempDir);
			directoryCreate(tempDir & "level1/level2/level3/");
			fileWrite(tempDir & "level1/level2/level3/deep.txt", "deep content");
			
			// Create TGZ archive using compress function
			compress("tgz", tempDir, tgzFile,false);
			
			// Test reading from nested path
			var deepPath = "tgz://#tgzFile#!/level1/level2/level3/deep.txt";
			assertTrue(fileExists(deepPath));
			var content = fileRead(deepPath);
			assertEquals(content, "deep content");
			
			// the archive is read-only, writing a new entry fails
			var newDeepPath = "tgz://#tgzFile#!/level1/level2/level3/newfile.txt";
			expect( function(){ fileWrite(newDeepPath, "new deep content"); } ).toThrow();
			assertFalse(fileExists(newDeepPath));
		}
		finally {
			if (directoryExists(tempDir)) {
				try{directoryDelete(tempDir, true);}catch(ex) {}
			}
		}
	}


	private function getClassFor(scheme) {
		var pc=getPageContext();
		var config=pc.getConfig();
		var schemes={};
		loop array=config.getResourceProviders()	item="local.provider" {
			if(provider.scheme==arguments.scheme) return provider.class.name;
			schemes[provider.scheme]=provider.class.name;
		}
		throw "scheme [#arguments.scheme#] not found, only the following schemes are available [#serializeJson(schemes)#]"
		dump(config);
	}
} 
</cfscript>