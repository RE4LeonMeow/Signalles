package xyz.signalis.meow;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

/** Non-exported. Share a read-only URI grant for just the selected snapshot. */
public final class LogProvider extends ContentProvider {
    static final String AUTHORITY="xyz.signalis.meow.playtest";
    static final String NAME="Signalles-playtest.txt";
    @Override public boolean onCreate(){return true;}
    static Uri uri(File file){return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(file.getName()).build();}
    private File resolve(Uri uri){
        String name=uri.getLastPathSegment();
        if(!AUTHORITY.equals(uri.getAuthority())||uri.getPathSegments().size()!=1||!LogDocument.valid(name))
            throw new IllegalArgumentException("Invalid snapshot");
        return new File(new File(getContext().getCacheDir(),"playtest"),name);
    }
    @Override public String getType(Uri uri){resolve(uri);return "text/plain";}
    @Override public Cursor query(Uri uri,String[] columns,String selection,String[] args,String sort){
        File file=resolve(uri);
        if(columns==null)columns=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor cursor=new MatrixCursor(columns);
        if(file.isFile()){
            MatrixCursor.RowBuilder row=cursor.newRow();
            for(String key:columns){
                if(OpenableColumns.DISPLAY_NAME.equals(key))row.add(NAME);
                else if(OpenableColumns.SIZE.equals(key))row.add(file.length());
                else row.add(null);
            }
        }
        return cursor;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new FileNotFoundException("Read only");
        return ParcelFileDescriptor.open(resolve(uri),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Uri insert(Uri uri,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String s,String[] args){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues v,String s,String[] args){throw new UnsupportedOperationException();}
}
