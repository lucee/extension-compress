component extends="org.lucee.cfml.test.LuceeTestCase" labels="compress" {

	function beforeAll() {
		variables.base = getTempDirectory() & "ldev4959-" & createUUID() & "/";
		var src = base & "src/";
		directoryCreate(src & "d1/d2/", true);
		fileWrite(src & "root.txt", "root content");
		fileWrite(src & "d1/one.txt", "one");
		fileWrite(src & "d1/d2/two.txt", "two");
		var big = createObject("java", "java.lang.StringBuilder").init();
		for (var i = 1; i <= 20000; i++) big.append("line " & i & chr(10));
		variables.bigContent = big.toString();
		fileWrite(src & "d1/big.txt", variables.bigContent);
		variables.archives = {};
		loop list="tar,tgz" item="local.fmt" {
			variables.archives[fmt] = base & "test." & fmt;
			compress(fmt, src, variables.archives[fmt], false);
		}
	}

	function afterAll() {
		if (directoryExists(variables.base)) directoryDelete(variables.base, true);
	}

	function run( testResults, testBox ) {
		describe( title="LDEV-4959 tar and tgz resources", body=function() {
			loop list="tar,tgz" item="local.fmt" {
				var f = fmt;

				it(title="#f#: lookups on a missing archive return false and do not create it", data={ fmt: f }, body=function( data ) {
					var missing = variables.base & "missing-" & createUUID() & "." & data.fmt;
					expect( fileExists( data.fmt & "://" & missing & "!/x.txt" ) ).toBeFalse();
					expect( directoryExists( data.fmt & "://" & missing & "!/d1" ) ).toBeFalse();
					expect( fileExists( missing ) ).toBeFalse();
				});

				it(title="#f#: lookups do not write anything to the temp directory", data={ fmt: f }, body=function( data ) {
					var copy = variables.base & "lookup-" & createUUID() & "." & data.fmt;
					fileCopy( variables.archives[data.fmt], copy );
					var before = countTempFiles();
					var p = data.fmt & "://" & copy & "!/";
					expect( fileExists( p & "root.txt" ) ).toBeTrue();
					expect( fileExists( p & "d1/d2/two.txt" ) ).toBeTrue();
					expect( fileExists( p & "nope.txt" ) ).toBeFalse();
					expect( directoryExists( p & "d1/d2" ) ).toBeTrue();
					expect( directoryList( p & "d1", false, "name" ).sort("text") ).toBe( [ "big.txt", "d2", "one.txt" ] );
					expect( countTempFiles() ).toBe( before );
				});

				it(title="#f#: entries are read with the right content and metadata", data={ fmt: f }, body=function( data ) {
					var p = data.fmt & "://" & variables.archives[data.fmt] & "!/";
					expect( fileRead( p & "root.txt" ) ).toBe( "root content" );
					expect( fileRead( p & "d1/one.txt" ) ).toBe( "one" );
					expect( fileRead( p & "d1/d2/two.txt" ) ).toBe( "two" );
					expect( fileRead( p & "d1/big.txt" ) ).toBe( variables.bigContent );
					expect( getFileInfo( p & "d1/big.txt" ).size ).toBe( len( variables.bigContent ) );
					expect( getFileInfo( p & "d1" ).type ).toBe( "directory" );
					// repeated reads of the same entry
					for (var i = 1; i <= 50; i++) expect( fileRead( p & "d1/one.txt" ) ).toBe( "one" );
					var all = directoryList( p, true, "path", "", "", "file" );
					expect( arrayLen( all ) ).toBe( 4 );
				});

				it(title="#f#: reading a directory or a missing entry fails", data={ fmt: f }, body=function( data ) {
					var p = data.fmt & "://" & variables.archives[data.fmt] & "!/";
					expect( function(){ fileRead( p & "nope.txt" ); } ).toThrow();
					expect( function(){ fileRead( p & "d1" ); } ).toThrow();
				});

				it(title="#f#: the archive is read-only and stays unchanged", data={ fmt: f }, body=function( data ) {
					var copy = variables.base & "ro-" & createUUID() & "." & data.fmt;
					fileCopy( variables.archives[data.fmt], copy );
					var before = hash( fileReadBinary( copy ) );
					var p = data.fmt & "://" & copy & "!/";
					expect( function(){ fileWrite( p & "new.txt", "x" ); } ).toThrow();
					expect( function(){ fileWrite( p & "root.txt", "x" ); } ).toThrow();
					expect( function(){ fileAppend( p & "root.txt", "x" ); } ).toThrow();
					expect( function(){ fileDelete( p & "root.txt" ); } ).toThrow();
					expect( function(){ directoryCreate( p & "newdir" ); } ).toThrow();
					expect( function(){ fileCopy( variables.archives[data.fmt], p & "copy.bin" ); } ).toThrow();
					sleep( 300 ); // nothing may be written asynchronously either
					expect( hash( fileReadBinary( copy ) ) ).toBe( before );
					expect( fileRead( p & "root.txt" ) ).toBe( "root content" );
					expect( fileExists( p & "new.txt" ) ).toBeFalse();
				});

				it(title="#f#: a changed archive is picked up", data={ fmt: f }, body=function( data ) {
					var dir = variables.base & "chg-" & createUUID() & "/";
					directoryCreate( dir & "src/", true );
					fileWrite( dir & "src/a.txt", "first" );
					var arc = dir & "a." & data.fmt;
					compress( data.fmt, dir & "src/", arc, false );
					var p = data.fmt & "://" & arc & "!/";
					expect( fileRead( p & "a.txt" ) ).toBe( "first" );
					fileWrite( dir & "src/a.txt", "second version" );
					fileWrite( dir & "src/b.txt", "b" );
					sleep( 1100 );
					fileDelete( arc );
					compress( data.fmt, dir & "src/", arc, false );
					expect( fileRead( p & "a.txt" ) ).toBe( "second version" );
					expect( fileExists( p & "b.txt" ) ).toBeTrue();
				});

				it(title="#f#: the archive must be a local file", data={ fmt: f }, body=function( data ) {
					var ramArc = "ram://ldev4959-" & createUUID() & "." & data.fmt;
					fileCopy( variables.archives[data.fmt], ramArc );
					expect( function(){ fileRead( data.fmt & "://" & ramArc & "!/root.txt" ); } ).toThrow();
					expect( function(){ fileRead( data.fmt & "://http://localhost:1/x." & data.fmt & "!/root.txt" ); } ).toThrow();
					expect( function(){ directoryList( data.fmt & "://http://localhost:1/x." & data.fmt & "!/" ); } ).toThrow();
				});
			}

			it(title="tar entries named with ./ and parent segments", body=function() {
				var dir = variables.base & "names-" & createUUID() & "/";
				directoryCreate( dir, true );
				var arc = dir & "names.tar";
				var os = createObject( "java", "java.io.FileOutputStream" ).init( arc );
				var tos = createObject( "java", "org.apache.commons.compress.archivers.tar.TarArchiveOutputStream", "org.apache.commons.commons-compress" ).init( os );
				tos.setLongFileMode( 3 ); // POSIX
				addTarEntry( tos, "./dot/a.txt", "a" );
				addTarEntry( tos, "../up.txt", "up" );
				addTarEntry( tos, "x/../../up2.txt", "up2" );
				addTarEntry( tos, repeatString( "long/", 30 ) & "deep.txt", "deep" );
				tos.close();
				var p = "tar://" & arc & "!/";
				expect( fileRead( p & "dot/a.txt" ) ).toBe( "a" );
				expect( fileRead( p & repeatString( "long/", 30 ) & "deep.txt" ) ).toBe( "deep" );
				expect( fileExists( p & "up.txt" ) ).toBeFalse();
				expect( fileExists( p & "up2.txt" ) ).toBeFalse();
				expect( directoryList( p, false, "name" ).sort("text") ).toBe( [ "dot", "long" ] );
			});
		});
	}

	private function addTarEntry( tos, name, content ) {
		var bytes = charsetDecode( arguments.content, "utf-8" );
		var e = createObject( "java", "org.apache.commons.compress.archivers.tar.TarArchiveEntry", "org.apache.commons.commons-compress" ).init( arguments.name );
		e.setSize( arrayLen( bytes ) );
		arguments.tos.putArchiveEntry( e );
		arguments.tos.write( bytes );
		arguments.tos.closeArchiveEntry();
	}

	private numeric function countTempFiles() {
		var d = getTempDirectory() & "compress";
		if ( !directoryExists( d ) ) return 0;
		return arrayLen( directoryList( d, true, "path", "", "", "file" ) );
	}
}
