import { areSamePath, baseNameOf, directoryNameOf, extensionOf, fileNameOf, fileUrlOf, parentPathOf } from './file-paths';

describe('file paths', () => {
  it('encodes every segment of a file URL', () => {
    expect(fileUrlOf('/Users/me/Corpus/S3.wav')).toBe('file:///Users/me/Corpus/S3.wav');
    expect(fileUrlOf('/a/Session #3/what? 100%.wav')).toBe('file:///a/Session%20%233/what%3F%20100%25.wav');
    expect(fileUrlOf('/a/été.wav')).toBe('file:///a/%C3%A9t%C3%A9.wav');
    expect(fileUrlOf('file:///a/S%203.wav')).toBe('file:///a/S%203.wav');
  });

  it('keeps the drive and the shares of Windows', () => {
    expect(fileUrlOf('C:\\Corpus\\S 3.wav')).toBe('file:///C:/Corpus/S%203.wav');
    expect(fileUrlOf('\\\\server\\share\\S3.wav')).toBe('file://server/share/S3.wav');
  });

  it('compares absolute paths', () => {
    expect(areSamePath('/Volumes/Disk/Kakabe/', '/Volumes/Disk/Kakabe')).toBeTrue();
    expect(areSamePath('/corpus/E\u0301te\u0301', '/corpus/\u00c9t\u00e9')).toBeTrue();
    expect(areSamePath('/', '/')).toBeTrue();
    expect(areSamePath('/corpus/a', '/corpus/A')).toBeFalse();
    expect(areSamePath('', '')).toBeFalse();
    expect(areSamePath(null, '/corpus')).toBeFalse();
  });

  it('names a directory', () => {
    expect(directoryNameOf('/Volumes/Disk/Kakabe/')).toBe('Kakabe');
    expect(directoryNameOf('C:\\corpus\\Kakabe\\')).toBe('Kakabe');
    expect(directoryNameOf('')).toBe('');
  });

  it('gives the parts of a path', () => {
    expect(fileNameOf('Sessions/S3/S3.wav')).toBe('S3.wav');
    expect(fileNameOf('C:\\Corpus\\S3.wav')).toBe('S3.wav');
    expect(parentPathOf('Sessions/S3/S3.wav')).toBe('Sessions/S3');
    expect(parentPathOf('S3.wav')).toBe('');
    expect(extensionOf('Sessions.old/S3.WAV')).toBe('wav');
    expect(extensionOf('Sessions.old/README')).toBe('');
    expect(extensionOf('.hidden')).toBe('');
    expect(baseNameOf('Sessions/S3.wav.annotations.eaf')).toBe('S3.wav.annotations');
  });
});
