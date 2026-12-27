package com.yagay.yfiles;
import android.content.Context;
import android.view.View;
import android.widget.*;
import com.yagay.ysuite.pluginsdk.*;
import org.json.*;
import com.explorer.fileexplorer.core.model.FileItem;
import com.explorer.fileexplorer.core.model.ConflictNamePolicy;
public final class PluginService extends HostedPluginService {
    @Override protected Page createPage(Context context) {
        PluginForm f=new PluginForm(context);

        f.title("YFiles · 文件浏览");
        EditText path=f.input("共享存储相对路径","");
        LinearLayout rows=new LinearLayout(context);rows.setOrientation(LinearLayout.VERTICAL);f.body.addView(rows);
        TextView status=f.text("");
        EditText selected=f.input("源文件或新文件夹（相对路径）","");
        EditText destination=f.input("目标路径（相对路径）","");
        java.util.function.Consumer<String> mutate=op->{
            try {JSONObject data=new JSONObject().put("source",f.t(selected)).put("destination",f.t(destination));requestData("mutation",op,data.toString());}
            catch(JSONException error){status.setText("路径无效");}
        };
        f.button("新建文件夹",()->mutate.accept("mkdir"));
        f.button("复制文件",()->mutate.accept("copy_file"));
        f.button("复制整个目录",()->mutate.accept("copy_tree"));
        f.button("压缩为 ZIP",()->mutate.accept("zip_create"));
        f.button("解压 ZIP 到新目录",()->mutate.accept("zip_extract"));
        f.button("移动 / 重命名",()->mutate.accept("move_file"));
        f.button("生成保留两份的目标名",()->{
            String from=f.t(selected),to=f.t(destination);
            if(!to.isEmpty())destination.setText(ConflictNamePolicy.INSTANCE.pathWithName(to,ConflictNamePolicy.INSTANCE.suffix("copy",from,to)));
        });
        f.button("删除文件或空文件夹",()->mutate.accept("delete_file"));
        f.button("打开目录",()->requestData("files","list_files",f.t(path)));
        f.button("上一级",()->{String p=f.t(path);int i=p.lastIndexOf('/');path.setText(i<0?"":p.substring(0,i));requestData("files","list_files",f.t(path));});
        f.title("网络文件");
        Spinner protocol=new Spinner(context);String[] protocols={"SFTP","FTPS","SMB","WEBDAV","FTP"};protocol.setAdapter(new ArrayAdapter<>(context,android.R.layout.simple_spinner_dropdown_item,protocols));f.body.addView(protocol);
        EditText host=f.input("服务器主机名或 IP",""),port=f.input("端口","22"),username=f.input("用户名",""),password=f.input("密码","");
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        protocol.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(android.widget.AdapterView<?> a,View v,int i,long id){port.setText(new String[]{"22","990","445","443","21"}[i]);}
            public void onNothingSelected(android.widget.AdapterView<?> a){}
        });
        EditText share=f.input("SMB 共享名",""),rootPath=f.input("服务器初始目录",""),remote=f.input("相对远程路径","");
        EditText local=f.input("共享存储相对文件路径",""),dest=f.input("远程目标目录 / 新名称 / 搜索词","");
        TextView networkStatus=f.text("未连接");LinearLayout remoteRows=new LinearLayout(context);remoteRows.setOrientation(LinearLayout.VERTICAL);f.body.addView(remoteRows);
        final JSONObject[] pending={null};final int[] offset={0};
        java.util.function.Consumer<String> net=op->{
            try{JSONObject data=new JSONObject().put("path",f.t(remote)).put("local",f.t(local)).put("destination",f.t(dest))
                .put("name",f.t(dest)).put("query",f.t(dest)).put("offset",offset[0]);requestData("net",op,data.toString());}
            catch(Exception e){networkStatus.setText("参数无效");}
        };
        EditText profileName=f.input("服务器配置名称","");
        Spinner profiles=new Spinner(context);f.body.addView(profiles);final JSONArray[] savedProfiles={new JSONArray()};
        f.button("保存服务器配置（宿主加密）",()->{
            try{JSONObject data=new JSONObject().put("name",f.t(profileName)).put("protocol",protocols[protocol.getSelectedItemPosition()]).put("host",f.t(host)).put("port",Integer.parseInt(f.t(port)))
                .put("username",f.t(username)).put("password",password.getText().toString()).put("share",f.t(share)).put("root",f.t(rootPath));requestData("net","net_profile_save",data.toString());password.setText("");}
            catch(Exception e){networkStatus.setText("配置参数无效");}
        });
        f.button("读取服务器配置列表",()->requestData("net","net_profile_list","{}"));
        f.button("连接选定服务器",()->{try{int i=profiles.getSelectedItemPosition();if(i>=0)requestData("net","net_connect",new JSONObject().put("profile",savedProfiles[0].getJSONObject(i).getString("id")).toString());}catch(Exception e){networkStatus.setText("配置无效");}});
        f.button("导入选定 SFTP 配置的 SSH 私钥",()->{try{int i=profiles.getSelectedItemPosition();if(i>=0)requestData("net","net_profile_key_import",savedProfiles[0].getJSONObject(i).getString("id"));}catch(Exception e){networkStatus.setText("配置无效");}});
        f.button("移除选定服务器的 SSH 私钥",()->{try{int i=profiles.getSelectedItemPosition();if(i>=0)requestData("net","net_profile_key_remove",new JSONObject().put("id",savedProfiles[0].getJSONObject(i).getString("id")).toString());}catch(Exception e){networkStatus.setText("配置无效");}});
        f.text("SFTP 使用私钥时，配置中的密码为私钥口令。私钥由 Suite 文件选择器导入并加密保存。");
        f.button("删除选定服务器配置",()->{try{int i=profiles.getSelectedItemPosition();if(i>=0)requestData("net","net_profile_delete",new JSONObject().put("id",savedProfiles[0].getJSONObject(i).getString("id")).toString());}catch(Exception e){networkStatus.setText("配置无效");}});
        f.button("连接服务器",()->{
            try{JSONObject data=new JSONObject().put("protocol",protocols[protocol.getSelectedItemPosition()]).put("host",f.t(host)).put("port",Integer.parseInt(f.t(port)))
                .put("username",f.t(username)).put("password",password.getText().toString()).put("share",f.t(share)).put("root",f.t(rootPath));
                pending[0]=null;requestData("net","net_connect",data.toString());
            }catch(Exception e){networkStatus.setText("连接参数无效");}
        });
        f.button("信任已核对的 SFTP 指纹",()->{
            if(pending[0]==null){networkStatus.setText("没有待确认的主机密钥");return;}
            requestData("net","net_trust",pending[0].toString());pending[0]=null;
        });
        f.button("断开连接",()->{net.accept("net_disconnect");password.setText("");});
        f.button("打开远程目录",()->{offset[0]=0;net.accept("net_list");});
        f.button("远程上一级",()->{String p=f.t(remote);int i=p.lastIndexOf('/');remote.setText(i<0?"":p.substring(0,i));offset[0]=0;net.accept("net_list");});
        f.button("下一页",()->{if(offset[0]>=0)net.accept("net_list");});
        f.button("下载文件",()->net.accept("net_download"));
        f.button("上传文件",()->net.accept("net_upload"));
        f.button("远程新建目录",()->net.accept("net_mkdir"));
        f.button("远程重命名",()->net.accept("net_rename"));
        f.button("远程复制",()->net.accept("net_copy"));
        f.button("远程移动",()->net.accept("net_move"));
        f.button("远程删除",()->net.accept("net_delete"));
        f.button("远程文件信息",()->net.accept("net_info"));
        f.button("远程统计大小",()->net.accept("net_size"));
        f.button("远程 SHA-256",()->net.accept("net_checksum"));
        f.button("远程搜索",()->net.accept("net_search"));
        f.title("云盘 · Google Drive / Dropbox / OneDrive");
        f.text("使用已授权的访问令牌连接；账户由宿主密钥库加密保存，禁用后停止调用，解除账户连接可删除令牌。");
        Spinner cloudKind=new Spinner(context);String[] cloudKinds={"GoogleDrive","Dropbox","OneDrive"};
        cloudKind.setAdapter(new ArrayAdapter<>(context,android.R.layout.simple_spinner_dropdown_item,cloudKinds));f.body.addView(cloudKind);
        EditText account=f.input("账户显示名称",""),token=f.input("访问令牌","");
        token.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText cloudPath=f.input("当前云盘项目 ID",""),cloudDestination=f.input("目标目录 ID",""),cloudName=f.input("新名称 / 搜索词",""),cloudLocal=f.input("共享存储相对路径","");
        LinearLayout cloudRows=new LinearLayout(context);cloudRows.setOrientation(LinearLayout.VERTICAL);f.body.addView(cloudRows);
        TextView cloudStatus=f.text("未连接");final int[] cloudOffset={0};final String[] cloudParent={""};
        java.util.function.Consumer<String> cloud=op->{
            try{JSONObject data=new JSONObject().put("path",f.t(cloudPath)).put("destination",f.t(cloudDestination)).put("name",f.t(cloudName))
                .put("query",f.t(cloudName)).put("local",f.t(cloudLocal)).put("offset",cloudOffset[0]).put("id",f.t(cloudPath).split("::",2)[0]);
                requestData("cloud",op,data.toString());}catch(Exception e){cloudStatus.setText("参数无效");}
        };
        f.button("添加云盘账户",()->{
            try{JSONObject data=new JSONObject().put("name",f.t(account)).put("kind",cloudKinds[cloudKind.getSelectedItemPosition()]).put("token",token.getText().toString());
                requestData("cloud","cloud_add",data.toString());token.setText("");}catch(Exception e){cloudStatus.setText("连接参数无效");}
        });
        f.button("云盘账户列表",()->{cloudPath.setText("");cloudOffset[0]=0;cloud.accept("cloud_list");});
        f.button("打开当前目录",()->{cloudOffset[0]=0;cloud.accept("cloud_list");});
        f.button("云盘上一级",()->{cloudPath.setText(cloudParent[0]);cloudOffset[0]=0;cloud.accept("cloud_list");});
        f.button("云盘下一页",()->{if(cloudOffset[0]>=0)cloud.accept("cloud_list");});
        f.button("解除当前账户连接",()->cloud.accept("cloud_forget"));
        f.button("云盘搜索",()->{cloudOffset[0]=0;cloud.accept("cloud_search");});
        f.button("云盘文件信息",()->cloud.accept("cloud_info"));
        f.button("云盘新建目录",()->cloud.accept("cloud_mkdir"));
        f.button("云盘新建文件",()->cloud.accept("cloud_create"));
        f.button("云盘下载文件",()->cloud.accept("cloud_download"));
        f.button("云盘上传文件",()->cloud.accept("cloud_upload"));
        f.button("云盘重命名",()->cloud.accept("cloud_rename"));
        f.button("云盘复制",()->cloud.accept("cloud_copy"));
        f.button("云盘移动",()->cloud.accept("cloud_move"));
        f.button("云盘删除",()->cloud.accept("cloud_delete"));
        f.title("跨协议批量复制");
        f.text("使用已连接的网络服务器与云盘。最多4项、128 MiB，不删除源文件。");
        final JSONArray[] cross={new JSONArray()};TextView crossStatus=f.text("待复制：0");
        java.util.function.Consumer<String> addCross=direction->{try{
            if(cross[0].length()>=4){crossStatus.setText("最多4项");return;}
            String n=direction.equals("cloud_to_cloud")?f.t(cloudPath):f.t(remote),c=direction.equals("cloud_to_net")?f.t(cloudPath):f.t(cloudDestination);
            if(n.isBlank()||c.isBlank())throw new IllegalArgumentException();
            JSONObject item=new JSONObject().put("direction",direction).put(direction.equals("cloud_to_cloud")?"source":"net",n).put("cloud",c).put("name",f.t(cloudName));
            if(!direction.equals("cloud_to_net")&&f.t(cloudName).isBlank())throw new IllegalArgumentException();
            cross[0].put(item);crossStatus.setText("待复制："+cross[0].length());
        }catch(Exception e){crossStatus.setText("请填写源、目标和文件名");}};
        f.button("加入网络文件 → 云盘目标目录",()->addCross.accept("net_to_cloud"));
        f.button("加入云盘当前文件 → 网络目标文件",()->addCross.accept("cloud_to_net"));
        f.button("加入当前云盘文件 → 另一云盘目录",()->addCross.accept("cloud_to_cloud"));
        f.button("清空待复制清单",()->{cross[0]=new JSONArray();crossStatus.setText("待复制：0");});
        f.button("执行跨协议复制",()->{try{if(cross[0].length()==0)return;requestData("cross","provider_copy",new JSONObject().put("items",cross[0]).toString());}catch(Exception e){crossStatus.setText("参数无效");}});
        return new Page(){public View view(){return f.view();}
            public void dataResult(String r,String op,String code,String payload){
                if("provider_copy".equals(op)){crossStatus.setText(code+" · "+payload);if("COMPLETED".equals(code))cross[0]=new JSONArray();return;}
                if(op.startsWith("cloud_")){
                    cloudStatus.setText(code);
                    try{
                        if("COMPLETED".equals(code)&&op.equals("cloud_add")){cloudPath.setText("");cloudOffset[0]=0;cloud.accept("cloud_list");}
                        else if("COMPLETED".equals(code)&&(op.equals("cloud_list")||op.equals("cloud_search"))){
                            JSONObject response=new JSONObject(payload);cloudParent[0]=response.getString("parent");cloudOffset[0]=response.getInt("next");
                            JSONArray items=response.getJSONArray("items");cloudRows.removeAllViews();
                            for(int i=0;i<items.length();i++){JSONObject item=items.getJSONObject(i);String p=item.getString("path");boolean dir=item.getBoolean("directory");
                                TextView row=f.theme.label((dir?"📁 ":"")+item.getString("name")+(dir?"":" · "+FileItem.Companion.formatSize(item.optLong("size"))),16,f.theme.getText(),false);
                                cloudRows.addView(row);row.setPadding(8,15,8,15);row.setOnClickListener(v->{cloudPath.setText(p);if(dir){cloudOffset[0]=0;cloud.accept("cloud_list");}});
                                row.setOnLongClickListener(v->{cloudDestination.setText(p);return true;});
                            }
                        }else if(!payload.isBlank())cloudStatus.setText(code+" · "+payload);
                    }catch(Exception e){cloudStatus.setText("云盘响应解析失败");}
                    return;
                }
                if(op.startsWith("net_")){
                    networkStatus.setText(code+(payload.isBlank()?"":" · "+(op.equals("net_list")?"":payload)));
                    try{
                        if("COMPLETED".equals(code)&&"net_profile_list".equals(op)){
                            savedProfiles[0]=new JSONArray(payload);java.util.ArrayList<String> labels=new java.util.ArrayList<>();
                            for(int i=0;i<savedProfiles[0].length();i++){JSONObject p=savedProfiles[0].getJSONObject(i);labels.add(p.getString("name")+" · "+p.getString("protocol")+" "+p.getString("host"));}
                            profiles.setAdapter(new ArrayAdapter<>(context,android.R.layout.simple_spinner_dropdown_item,labels));networkStatus.setText("已读取 "+labels.size()+" 个配置");return;
                        }
                        if("HOST_KEY_UNKNOWN".equals(code)){pending[0]=new JSONObject(payload);networkStatus.setText("请独立核对服务器 SHA-256 指纹后信任：\n"+pending[0].getString("fingerprint"));}
                        else if("HOST_KEY_CHANGED".equals(code)){pending[0]=null;networkStatus.setText("服务器密钥已变化，拒绝连接，请检查服务器。\n"+payload);}
                        if("COMPLETED".equals(code)&&"net_list".equals(op)){
                            JSONObject data=new JSONObject(payload);JSONArray files=data.getJSONArray("items");offset[0]=data.getInt("next");remoteRows.removeAllViews();
                            for(int i=0;i<files.length();i++){JSONObject item=files.getJSONObject(i);String p=item.getString("path");boolean directory=item.optBoolean("directory");
                                TextView row=f.theme.label((directory?"📁 ":"")+item.getString("name")+(directory?"":"  ·  "+FileItem.Companion.formatSize(item.optLong("size"))),16,f.theme.getText(),false);
                                row.setPadding(8,15,8,15);remoteRows.addView(row);row.setOnClickListener(v->{remote.setText(p);if(directory){offset[0]=0;net.accept("net_list");}});
                                row.setOnLongClickListener(v->{remote.setText(p);return true;});
                            }
                        }
                    }catch(Exception e){networkStatus.setText("远程响应解析失败");}
                    return;
                }
                status.setText(code);if(!op.equals("list_files"))return;rows.removeAllViews();if(!code.equals("COMPLETED"))return;
                try{JSONArray files=new JSONArray(payload);
                    for(int i=0;i<files.length();i++){JSONObject file=files.getJSONObject(i);String name=file.getString("name");boolean dir=file.getBoolean("directory");
                        TextView row=f.theme.label((dir?"📁 ":"")+name+(dir?"":"  ·  "+FileItem.Companion.formatSize(file.getLong("size"))),16,f.theme.getText(),false);
                        row.setPadding(8,15,8,15);rows.addView(row);
                        row.setOnLongClickListener(v->{String base=f.t(path);selected.setText(base.isEmpty()?name:base+"/"+name);return true;});
                        if(!dir)row.setOnClickListener(v->{String base=f.t(path);selected.setText(base.isEmpty()?name:base+"/"+name);});
                        if(dir)row.setOnClickListener(v->{String base=f.t(path);path.setText(base.isEmpty()?name:base+"/"+name);requestData("files","list_files",f.t(path));});
                    }
                }catch(Exception e){status.setText("目录数据无效");}
            }
        };
    }
}
