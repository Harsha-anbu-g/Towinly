import { writeFileSync } from 'node:fs';
import { bakeLight } from './logo3d/light.mjs';
import { createMesh, mirrored, visible } from './logo3d/mesh.mjs';
import { addHead, addLegs } from './logo3d/limbs.mjs';
import { addPlates } from './logo3d/plates.mjs';
import { addShell, shellSurface } from './logo3d/shell.mjs';
import { pack } from './logo3d/pack.mjs';

const target = new URL('../src/components/logo3d/model.js', import.meta.url);
const mesh = createMesh();
const surface = shellSurface();

addShell(mesh, surface);
addPlates(mesh, surface);
addHead(mesh);
addLegs(mesh);
bakeLight(mirrored(mesh), mesh.verts);

const { verts, indices, data } = pack(visible(mesh));
writeFileSync(target, `export const VERTS = ${verts};\nexport const INDICES = ${indices};\nexport const DATA = '${data}';\n`);
console.log(`3D logo rebuilt: ${verts} points and ${indices / 3} triangles per half, ${data.length} characters.`);
